/* Copyright (C) 2026 the aas-camel-dmp Authors
 * SPDX-License-Identifier: MIT */
package dk.aau.smartproductionlab.dmp.core.configuration.route.core;

import java.util.Map;

/** Protocol-neutral invocation outcome failure for a source adapter to translate. */
public final class ConnectorInvocationException extends RuntimeException {
	/**
	 * What is known of the device: {@code REMOTE}, it answered with an error or with what cannot be read;
	 * {@code TIMEOUT} and {@code TRANSPORT}, it was sent something and nothing says what came of it;
	 * {@code NOT_SENT}, it was not reached; {@code CONFIGURATION}, the invocation cannot be made as configured.
	 */
	public enum Category { REMOTE, TIMEOUT, CONFIGURATION, TRANSPORT, NOT_SENT }

	private final Category category;
	private final String connectorCode;
	private final Map<String, Object> details;

	public ConnectorInvocationException(Category category, String connectorCode,
			String message, Map<String, Object> details) {
		this(category, connectorCode, message, details, null);
	}

	/** A failure caused by {@code cause}, which the log keeps. */
	public ConnectorInvocationException(Category category, String connectorCode,
			String message, Map<String, Object> details, Throwable cause) {
		super(message, cause);
		this.category = category;
		this.connectorCode = connectorCode;
		this.details = Map.copyOf(details);
	}

	public Category getCategory() { return category; }
	public String getConnectorCode() { return connectorCode; }
	public Map<String, Object> getDetails() { return details; }
}
