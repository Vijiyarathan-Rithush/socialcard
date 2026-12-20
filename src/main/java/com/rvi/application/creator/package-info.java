/**
 * Fluent builders for typed NDEF content and messages.
 *
 * Builders are mutable and intended for use by one thread at a time.
 * Set the required fields, then call {@code build()} to validate and create an immutable value. Add values to {@link com.rvi.application.creator.NDefMessageCreator} in the order they should appear on the tag.
 *
 * <p>Example with the corresponding types imported
 * <pre>{@code
 * final NDefMessage message = new NDefMessageCreator()
 *         .add(new NDefUri("https://example.org"))
 *         .add(new NDefText("Welcome", "en"))
 *         .build();
 * }</pre>
 */
package com.rvi.application.creator;
