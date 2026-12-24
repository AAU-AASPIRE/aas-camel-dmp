/* Copyright (C) 2026 the aas-camel-dmp Authors
 * SPDX-License-Identifier: MIT */
package dk.aau.smartproductionlab.dmp.opcua.component;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.concurrent.ExecutionException;

import dk.aau.smartproductionlab.dmp.core.configuration.route.core.ConnectorInvocationException;
import dk.aau.smartproductionlab.dmp.opcua.configuration.OpcUaEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.eclipse.milo.opcua.stack.core.StatusCodes;
import org.eclipse.milo.opcua.stack.core.UaException;
import org.eclipse.milo.opcua.stack.core.UaServiceFaultException;
import org.eclipse.milo.opcua.stack.core.types.builtin.DateTime;
import org.eclipse.milo.opcua.stack.core.types.builtin.StatusCode;
import org.eclipse.milo.opcua.stack.core.types.builtin.unsigned.Unsigned;
import org.eclipse.milo.opcua.stack.core.types.structured.ResponseHeader;
import org.eclipse.milo.opcua.stack.core.types.structured.ServiceFault;
import org.junit.jupiter.api.Test;

/** A Method whose owning Object is named by a browse path, as a server that numbers its nodes anew at each start needs. */
class MethodEndpointTest {
	private static final String OWNER = "/0:Objects/1:Filling/1:Skills/1:Dispensing";
	private static final String METHOD = OWNER + "/1:Start";

	@Test
	void aMethodOwnedByABrowsePathKeepsBothAndReachesTheServerAtTheConfiguredHost() throws Exception {
		var sink = OpcUaEndpoint.sink("host.docker.internal", 4841, "", OWNER, null, null,
				Map.of("method", "RAW(" + METHOD + ")"));
		String uri = sink.uri(null);
		assertTrue(uri.contains("browsePath=RAW(" + OWNER + ")"), uri);
		assertTrue(uri.contains("overrideHost=true"), uri);

		try (var context = new DefaultCamelContext()) {
			var endpoint = assertInstanceOf(DmpOpcUaEndpoint.class, context.getEndpoint(uri));
			// The owner is resolved from the browse path at the call; the signature is read from the method alone.
			assertEquals(OWNER, endpoint.getBrowsePath());
			assertNull(endpoint.getNode());
			assertEquals(METHOD, endpoint.getMethod());
			assertTrue(endpoint.getConfiguration().isOverrideHost());
		}
	}

	@Test
	void aCallThatNeverLeftIsToldFromOneThatGotNoAnswer() throws Exception {
		try (var context = new DefaultCamelContext()) {
			var sink = OpcUaEndpoint.sink("127.0.0.1", 4841, "", OWNER, null, null, Map.of("method", "RAW(" + METHOD + ")"));
			var producer = new DmpOpcUaMethodProducer(assertInstanceOf(DmpOpcUaEndpoint.class, context.getEndpoint(sink.uri(null))));
			var exchange = new DefaultExchange(context);
			exchange.getMessage().setHeader(DmpOpcUaMethodProducer.CALL_TIMEOUT_HEADER, 300L);
			var failure = assertThrows(ConnectorInvocationException.class, () -> producer.process(exchange), "not connected");
			assertEquals(ConnectorInvocationException.Category.NOT_SENT, failure.getCategory());
		}
		var refused = new UaServiceFaultException(new ServiceFault(new ResponseHeader(DateTime.now(), Unsigned.uint(1),
				new StatusCode(StatusCodes.Bad_TooManyOperations), null, null, null)));
		assertEquals(ConnectorInvocationException.Category.REMOTE,
				DmpOpcUaMethodProducer.unanswered(new ExecutionException(refused)).getCategory(), "the server answered");
		assertTrue(DmpOpcUaMethodProducer.timedOut(new StatusCode(StatusCodes.Bad_Timeout)), "the server gave up on its device");
		assertEquals(ConnectorInvocationException.Category.TRANSPORT, DmpOpcUaMethodProducer.unanswered(
				new ExecutionException(new UaException(StatusCodes.Bad_ConnectionClosed))).getCategory());
	}

	@Test
	void anObservedVariableIsReachedAtTheConfiguredHostToo() {
		var source = OpcUaEndpoint.source("host.docker.internal", 4841, "", OWNER + "/1:State", null, null, Map.of());
		assertTrue(source.uri(null).contains("overrideHost=true"), source.uri(null));
	}
}
