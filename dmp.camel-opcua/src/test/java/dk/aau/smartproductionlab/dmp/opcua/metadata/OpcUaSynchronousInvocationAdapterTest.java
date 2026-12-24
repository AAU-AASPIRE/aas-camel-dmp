/* Copyright (C) 2026 the aas-camel-dmp Authors
 * SPDX-License-Identifier: MIT */
package dk.aau.smartproductionlab.dmp.opcua.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.impl.DefaultCamelContext;
import dk.aau.smartproductionlab.dmp.core.configuration.route.core.ConnectorInvocationException;
import dk.aau.smartproductionlab.dmp.core.configuration.route.core.SynchronousInvocationAdapter;
import org.eclipse.milo.opcua.stack.core.StatusCodes;
import org.eclipse.milo.opcua.stack.core.types.builtin.StatusCode;
import org.eclipse.milo.opcua.stack.core.types.structured.CallMethodResult;
import org.junit.jupiter.api.Test;

class OpcUaSynchronousInvocationAdapterTest {
	@Test
	void aSingleStringArgumentIsMappedByNameLikeAnyOtherArgument() throws Exception {
		var signature = new OpcUaMethodMetadataProvider.MethodSignature(List.of(
				new OpcUaMethodMetadataProvider.Argument("Command", "i=12", -1, List.of())), List.of());
		var adapter = new OpcUaSynchronousInvocationAdapter(
				new CamelOpcUaMethodMetadataProvider((context, uri) -> signature));
		try (var context = new DefaultCamelContext()) {
			var schema = new SynchronousInvocationAdapter.InvocationSchema(Map.of("Command", "string"),
					Set.of("Command"), Map.of(), Set.of(), Map.of());
			var variants = adapter.prepare(context, "milo-client:opc.tcp://unused:4840?node=RAW(ns=1;s=Object)&method=RAW(ns=1;s=Start)",
					Map.of("Command", "start"), schema).arguments();
			assertEquals(1, variants.length);
			assertEquals("start", variants[0].getValue(), "the value itself is sent, not a JSON document");
			var mismatch = org.junit.jupiter.api.Assertions.assertThrows(ConnectorInvocationException.class,
					() -> adapter.prepare(context, "milo-client:opc.tcp://unused:4840", Map.of("command", "start"), schema));
			assertEquals("METHOD_ARGUMENT_MISMATCH", mismatch.getConnectorCode());
		}
	}

	@Test
	void decodesPositionalCallResultUsingServerDeclaredNames() {
		var signature = new OpcUaMethodMetadataProvider.MethodSignature(List.of(), List.of(
				new OpcUaMethodMetadataProvider.Argument("Outcome", "i=1", -1, List.of()),
				new OpcUaMethodMetadataProvider.Argument("State", "i=12", -1, List.of())));
		Map<String, Object> result = OpcUaSynchronousInvocationAdapter.decode(
				new DefaultCamelContext(),
				Map.of("statusCode", Map.of("good", true),
						"outputArguments", List.of(true, "READY")), signature);
		assertEquals(true, result.get("Outcome"));
		assertEquals("READY", result.get("State"));
	}

	@Test
	void preservesUaFailureAsAConnectorNeutralRemoteOutcome() {
		var signature = new OpcUaMethodMetadataProvider.MethodSignature(List.of(), List.of());
		ConnectorInvocationException failure = assertThrows(ConnectorInvocationException.class,
				() -> OpcUaSynchronousInvocationAdapter.decode(new DefaultCamelContext(),
						Map.of("statusCode", Map.of("good", false, "value", "BadMethodInvalid")), signature));
		assertEquals(ConnectorInvocationException.Category.REMOTE, failure.getCategory());
		assertEquals("METHOD_STATUS_BAD", failure.getConnectorCode());
	}

	/** FORTE's server answers so when a Method takes longer than it waits: the module may still be at work. */
	@Test
	void aServerThatWaitedNoLongerIsNoAnswerOfTheDevice() {
		var signature = new OpcUaMethodMetadataProvider.MethodSignature(List.of(), List.of());
		for (var expected : Map.of(StatusCodes.Bad_Timeout, ConnectorInvocationException.Category.TIMEOUT,
				StatusCodes.Bad_InvalidState, ConnectorInvocationException.Category.REMOTE).entrySet()) {
			var failure = assertThrows(ConnectorInvocationException.class, () -> OpcUaSynchronousInvocationAdapter.decode(
					new DefaultCamelContext(), new CallMethodResult(new StatusCode(expected.getKey()), null, null, null), signature));
			assertEquals(expected.getValue(), failure.getCategory());
		}
	}
}
