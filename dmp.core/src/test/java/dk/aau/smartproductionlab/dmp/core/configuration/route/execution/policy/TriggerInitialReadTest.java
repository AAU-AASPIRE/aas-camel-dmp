/* Copyright (C) 2026 the aas-camel-dmp Authors
 * SPDX-License-Identifier: MIT */
package dk.aau.smartproductionlab.dmp.core.configuration.route.execution.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.seda.SedaEndpoint;
import org.apache.camel.test.junit5.CamelTestSupport;
import dk.aau.smartproductionlab.dmp.core.plan.Endpoint;
import dk.aau.smartproductionlab.dmp.core.plan.Evaluation;
import dk.aau.smartproductionlab.dmp.core.plan.MappingRoute;
import dk.aau.smartproductionlab.dmp.core.plan.Sink;
import dk.aau.smartproductionlab.dmp.core.plan.Source;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * Triggering sources with an initial read: the mapping evaluates once with what was read, without any update, and an
 * update that arrived first is not evaluated again. Each initial read waits for the value its test hands it on a
 * {@code seda:} queue.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TriggerInitialReadTest extends CamelTestSupport {

	@Override
	protected RouteBuilder createRouteBuilder() {
		return new RouteBuilder() {
			@Override
			public void configure() {
				add("both", Evaluation.ON_UPDATE);
				add("changed", Evaluation.ON_CHANGE);
				add("updated", Evaluation.ON_UPDATE);
			}

			private void add(String routeId, Evaluation evaluation) {
				new MappingRoute(routeId, List.of(source(routeId, "Point", evaluation), source(routeId, "Base", evaluation)),
						null, List.of(new Sink("out", null, Endpoint.of("mock:" + routeId))), null).build(this);
			}

			private Source source(String routeId, String id, Evaluation evaluation) {
				return new Source(id, id, Endpoint.of("direct:" + routeId + id), Source.Delivery.OBSERVED, 0)
						.withEvaluation(evaluation).withInitialRead(Endpoint.of("seda:" + routeId + id));
			}
		};
	}

	@Test
	void theMappingEvaluatesOnceEverySourceIsReadThoughNothingWasUpdated() throws Exception {
		evaluatesOnce("both");
	}

	@Test
	void aFirstValueThatWasReadCountsAsAChange() throws Exception {
		evaluatesOnce("changed");
	}

	private void evaluatesOnce(String mapping) throws Exception {
		MockEndpoint out = getMockEndpoint("mock:" + mapping);
		out.expectedMessageCount(1);
		template.sendBody("seda:" + mapping + "Point", "P");
		Thread.sleep(200);
		assertEquals(0, out.getReceivedCounter(), "the base is not read yet");
		template.sendBody("seda:" + mapping + "Base", "B");
		out.assertIsSatisfied(3000);
		Thread.sleep(300);
		assertEquals(1, out.getReceivedCounter(), "one evaluation for both reads");
		assertEquals(Map.of("Point", "P", "Base", "B"), out.getExchanges().get(0).getMessage().getBody());
	}

	@Test
	void anUpdateThatArrivedFirstIsKeptAndNotEvaluatedAgainByTheRead() throws Exception {
		MockEndpoint out = getMockEndpoint("mock:updated");
		template.sendBody("direct:updatedPoint", "NEW");
		template.sendBody("direct:updatedBase", "BASE");
		out.expectedMessageCount(1);
		out.assertIsSatisfied(3000);

		template.sendBody("seda:updatedPoint", "OLD");
		SedaEndpoint read = context.getEndpoint("seda:updatedPoint", SedaEndpoint.class);
		for (int i = 0; i < 50 && read.getCurrentQueueSize() > 0; i++) Thread.sleep(20);
		Thread.sleep(300);
		assertEquals(1, out.getReceivedCounter(), "the read is older than the update");
		assertEquals("NEW", ((Map<?, ?>) out.getExchanges().get(0).getMessage().getBody()).get("Point"));
	}
}
