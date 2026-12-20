/**
 * Fluent builders for typed NDEF content and messages.
 *
 * Set the required fields, then call {@code build()} to validate and create an immutable value. Add values to {@link com.rvi.application.creator.NDefMessageCreator} in the order they should appear on the tag.
 *
 * <p>Example (with the corresponding SocialCard types imported):
 * <pre>{@code
 * NDefMessage message = new NDefMessageCreator()
 *         .add(new NDefUri("https://example.org"))
 *         .add(new NDefText("Welcome", "en"))
 *         .build();
 * }</pre>
 */
package com.rvi.application.creator;
