/* Copyright (C) 2026 the aas-camel-dmp Authors
 * SPDX-License-Identifier: MIT */
package dk.aau.smartproductionlab.dmp.opcua.component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.camel.Exchange;
import org.apache.camel.component.milo.client.MiloClientConnection;
import org.apache.camel.support.DefaultProducer;
import dk.aau.smartproductionlab.dmp.core.configuration.route.core.ConnectorInvocationException;
import org.eclipse.milo.opcua.sdk.client.OpcUaClient;
import org.eclipse.milo.opcua.stack.core.StatusCodes;
import org.eclipse.milo.opcua.stack.core.UaException;
import org.eclipse.milo.opcua.stack.core.UaServiceFaultException;
import org.eclipse.milo.opcua.stack.core.types.builtin.NodeId;
import org.eclipse.milo.opcua.stack.core.types.builtin.StatusCode;
import org.eclipse.milo.opcua.stack.core.types.builtin.Variant;
import org.eclipse.milo.opcua.stack.core.types.builtin.unsigned.Unsigned;
import org.eclipse.milo.opcua.stack.core.types.structured.CallMethodResult;
import org.eclipse.milo.opcua.stack.core.types.structured.CallMethodRequest;
import org.eclipse.milo.opcua.stack.core.types.structured.CallRequest;
import org.eclipse.milo.opcua.stack.core.types.structured.CallResponse;

/**
 * One UA {@code Call} of the endpoint's Method on its owning Object. The body
 * is the positional input arguments ({@code Variant[]}); the reply body is the
 * {@code CallMethodResult}. Its status is the caller's to judge; a Call that
 * cannot be made or times out raises a {@link ConnectorInvocationException}.
 */
public final class DmpOpcUaMethodProducer extends DefaultProducer {
	/** Optional header: how long to wait for the Call, in milliseconds (default 30 s). */
	public static final String CALL_TIMEOUT_HEADER = "DmpOpcUaCallTimeout";
	private static final long DEFAULT_TIMEOUT_MS = 30_000;
	private final DmpOpcUaEndpoint endpoint;
	private MiloClientConnection connection;

	DmpOpcUaMethodProducer(DmpOpcUaEndpoint endpoint) {
		super(endpoint);
		this.endpoint = endpoint;
	}

	@Override
	protected void doStart() throws Exception {
		super.doStart();
		connection = endpoint.createConnection();
	}

	@Override
	protected void doStop() throws Exception {
		if (connection != null) endpoint.releaseConnection(connection);
		connection = null;
		super.doStop();
	}

	private OpcUaClient resolvedFor;
	private NodeId[] resolved;

	/** The Object and Method NodeIds, resolved once per session: a browse path is a TranslateBrowsePaths call. */
	private synchronized NodeId[] target(OpcUaClient client) throws UaException {
		if (resolvedFor != client) {
			resolved = new NodeId[] { endpoint.node(client),          // its node, or its AID browse path (uav_componentOf)
					OpcUaBrowsePaths.resolve(client, endpoint.getMethod()) };
			resolvedFor = client;
		}
		return resolved;
	}

	/**
	 * The Call as {@link OpcUaClient#callAsync} makes it, but with {@code timeoutMs} as its timeout hint: the client's
	 * requestTimeout (30 s, shared by every endpoint of the session) would otherwise end a longer call first.
	 */
	private static CompletableFuture<CallResponse> call(OpcUaClient client, NodeId token, CallMethodRequest request, long timeoutMs) {
		return client.sendRequestAsync(new CallRequest(client.newRequestHeader(token, Unsigned.uint(timeoutMs)),
				new CallMethodRequest[] { request })).thenApply(CallResponse.class::cast);
	}

	@Override
	public void process(Exchange exchange) {
		Variant[] pending = arguments(exchange.getMessage().getBody());
		Long timeout = exchange.getMessage().getHeader(CALL_TIMEOUT_HEADER, Long.class);
		long timeoutMs = timeout == null || timeout <= 0 ? DEFAULT_TIMEOUT_MS : timeout;
		long started = System.nanoTime();
		boolean sent = false, answered = false;
		try {
			// Not sent yet: while the connection (re)connects, the Call waits for it (a third of its time, at most 10 s).
			var client = OpcUaConnections.awaitClient(connection, timeoutMs / 3);
			if (client == null) throw new IllegalStateException("OPC UA client is not connected");
			Variant[] arguments = encoded(pending, client);
			NodeId[] target = target(client);
			var object = target[0];
			var method = target[1];
			NodeId token = client.getSessionAsync().get(Math.min(OpcUaConnections.MAX_WAIT_MS, remaining(timeoutMs, started)),
					TimeUnit.MILLISECONDS).getAuthenticationToken();
			long remainingMs = remaining(timeoutMs, started);
			sent = true;
			CallResponse response = call(client, token, new CallMethodRequest(object, method, arguments), remainingMs)
					.get(remainingMs, TimeUnit.MILLISECONDS);
			answered = true;
			if (response == null || response.getResults() == null || response.getResults().length != 1)
				throw new ConnectorInvocationException(ConnectorInvocationException.Category.REMOTE,
						"METHOD_RESULT_INVALID", "OPC UA Method returned an unreadable result", Map.of());
			CallMethodResult result = response.getResults()[0];
			// Structured outputs are decoded with the server's DataTypes.
			exchange.getMessage().setBody(result.getOutputArguments() == null ? result
					: new CallMethodResult(result.getStatusCode(), result.getInputArgumentResults(),
							result.getInputArgumentDiagnosticInfos(),
							(Variant[]) OpcUaStructures.decoded(result.getOutputArguments(), client)));
		} catch (TimeoutException timeoutFailure) {
			if (!sent) throw notSent(timeoutFailure);
			throw new ConnectorInvocationException(ConnectorInvocationException.Category.TIMEOUT,
					"METHOD_CALL_TIMEOUT", "OPC UA Method invocation timed out", Map.of("timeoutMillis", timeoutMs));
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw sent ? unanswered(interrupted) : notSent(interrupted);
		} catch (ConnectorInvocationException typed) {
			throw typed;
		} catch (ExecutionException | RuntimeException | org.eclipse.milo.opcua.stack.core.UaException failure) {
			if (answered) throw new ConnectorInvocationException(ConnectorInvocationException.Category.REMOTE, "METHOD_RESULT_INVALID",
					"OPC UA Method returned an unreadable result", Map.of("cause", String.valueOf(failure.getMessage())));
			throw sent ? unanswered(failure) : notSent(failure);
		}
	}

	private static long remaining(long timeoutMs, long started) {
		return Math.max(1, timeoutMs - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
	}

	private static Variant[] arguments(Object body) {
		if (body == null) return new Variant[0];
		if (body instanceof Variant[] variants) return variants;
		if (body instanceof List<?> values) return values.stream()
				.map(value -> value instanceof Variant variant ? variant : new Variant(value)).toArray(Variant[]::new);
		throw new ConnectorInvocationException(ConnectorInvocationException.Category.CONFIGURATION,
				"METHOD_ARGUMENTS_INVALID", "OPC UA Method arguments must be Variant[] or a list", Map.of());
	}

	/** Input arguments of a structured, enumerated or other non-simple DataType, encoded for the server. */
	private static Variant[] encoded(Variant[] arguments, org.eclipse.milo.opcua.sdk.client.OpcUaClient client) {
		Variant[] encoded = arguments.clone();
		for (int i = 0; i < encoded.length; i++) {
			if (!(encoded[i] != null && encoded[i].getValue() instanceof OpcUaStructures.Pending pending)) continue;
			try {
				encoded[i] = new Variant(OpcUaStructures.encode(pending.value(), NodeId.parse(pending.dataType()), client));
			} catch (IllegalArgumentException | org.eclipse.milo.opcua.stack.core.UaException mismatch) {
				throw new ConnectorInvocationException(ConnectorInvocationException.Category.CONFIGURATION,
						"METHOD_ARGUMENT_MISMATCH", "OPC UA Method argument does not fit its DataType",
						Map.of("argument", i, "cause", String.valueOf(mismatch.getMessage())));
			}
		}
		return encoded;
	}

	/** The server was not reached, or the Method is not on it: the Call was not sent. */
	private static ConnectorInvocationException notSent(Exception failure) {
		return new ConnectorInvocationException(ConnectorInvocationException.Category.NOT_SENT,
				"METHOD_NOT_CALLED", "OPC UA Method could not be called", Map.of("cause", String.valueOf(failure.getMessage())));
	}

	/** Whether a server's status says only that it waited no longer for its device: what the device did is not known. */
	public static boolean timedOut(StatusCode status) {
		return status != null && (status.getValue() == StatusCodes.Bad_Timeout || status.getValue() == StatusCodes.Bad_RequestTimeout);
	}

	/** The Call was sent: the server refused it with a service fault, or nothing says what became of it. */
	static ConnectorInvocationException unanswered(Exception failure) {
		boolean refused = false;
		for (Throwable cause = failure; cause != null && !refused; cause = cause.getCause())
			refused = cause instanceof UaServiceFaultException fault && !timedOut(fault.getStatusCode());
		return new ConnectorInvocationException(refused ? ConnectorInvocationException.Category.REMOTE
				: ConnectorInvocationException.Category.TRANSPORT,
				"METHOD_CALL_FAILED", "OPC UA Method invocation failed", Map.of("cause", String.valueOf(failure.getMessage())));
	}
}
