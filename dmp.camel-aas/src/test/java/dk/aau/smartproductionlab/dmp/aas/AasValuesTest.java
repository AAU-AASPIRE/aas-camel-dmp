/* Copyright (C) 2026 the aas-camel-dmp Authors
 * SPDX-License-Identifier: MIT */
package dk.aau.smartproductionlab.dmp.aas;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class AasValuesTest {
	@Test
	void aCoordinateReachesLuaWithItsValuesTypedAndItsRelativeToAsTheReference() {
		Map<String, Object> base = Map.of("type", "ModelReference",
				"keys", List.of(Map.of("type", "Submodel", "value", "urn:sm"), Map.of("type", "SubmodelElementCollection", "value", "Base")));
		Object coordinate = Map.of("modelType", "SubmodelElementCollection", "idShort", "TransferPoint", "value", List.of(
				Map.of("modelType", "Property", "idShort", "Y", "valueType", "xs:double", "value", "60.0"),
				Map.of("modelType", "ReferenceElement", "idShort", "RelativeTo", "value", base)));
		assertEquals(Map.of("Y", 60.0, "RelativeTo", base), AasValues.elementValue(coordinate));
	}

	@Test
	void aCoordinatesHistoryIsNoPartOfItsValue() {
		java.util.function.BiFunction<String, String, Object> collection = (idShort, semantic) -> Map.of("modelType", "SubmodelElementCollection",
				"idShort", idShort, "semanticId", Map.of("type", "ExternalReference", "keys",
						List.of(Map.of("type", "GlobalReference", "value", semantic))), "value", List.of());
		Object coordinate = Map.of("modelType", "SubmodelElementCollection", "idShort", "Service", "value", List.of(
				Map.of("modelType", "Property", "idShort", "X", "valueType", "xs:double", "value", "300"),
				collection.apply("Metadata", "https://admin-shell.io/idta/TimeSeries/Metadata/1/1"),
				collection.apply("Segments", "https://admin-shell.io/idta/TimeSeries/Segments/1/1"),
				collection.apply("Other", "urn:other")));
		assertEquals(Map.of("X", 300.0, "Other", Map.of()), AasValues.elementValue(coordinate));
	}
}
