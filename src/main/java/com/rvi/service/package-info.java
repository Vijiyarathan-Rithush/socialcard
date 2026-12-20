/**
 * Card connection lifecycle and application entry points.
 *
 * Start with {@link com.rvi.service.ReaderService#create()} and use the returned {@link com.rvi.service.IReaderService} in a try-with-resources block. Connect with a supported card present. Read or write the message, then close the service.
 *
 * <p>Example (with the corresponding SocialCard types imported):
 * <pre>{@code
 * try (IReaderService reader = ReaderService.create())
 * {
 *     reader.connect();
 *     reader.writeURI("https://example.org");
 *     System.out.println(reader.readURIs());
 * }
 * }</pre>
 */
package com.rvi.service;
