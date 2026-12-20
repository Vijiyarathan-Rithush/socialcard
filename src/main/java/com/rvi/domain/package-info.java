/**
 * Immutable values representing NDEF content and messages.
 *
 * Create typed values such as {@link com.rvi.domain.NDefUri} and {@link com.rvi.domain.NDefText}. The {@link com.rvi.domain.NDefMessage} holds validated NDEF bytes. Use the application package to encode or decode values without a reader.
 *
 * <p>Example (with the corresponding SocialCard types imported):
 * <pre>{@code
 * NDefUri link = new NDefUri("https://example.org");
 * NDefText greeting = new NDefText("Welcome", "en");
 * }</pre>
 */
package com.rvi.domain;
