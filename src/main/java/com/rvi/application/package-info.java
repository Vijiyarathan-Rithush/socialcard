/**
 * Encoding, decoding and reader integration for SocialCard.
 *
 * Use {@link com.rvi.application.NDefEncoder} and {@link com.rvi.application.NDefDecoder} for offline conversion. The TLV classes handle the tag-memory wrapper. For card access, start with {@link com.rvi.service.ReaderService} and use {@link com.rvi.application.ReaderMonitor} when insertion events are needed.
 *
 * <p>Example (with the corresponding SocialCard types imported):
 * <pre>{@code
 * NDefMessage message = new NDefEncoder().encodeURI("https://example.org");
 * byte[] tagData = new TlvEncoder().encode(message);
 * NDefMessage decoded = new TlvDecoder().decode(tagData);
 * }</pre>
 */
package com.rvi.application;
