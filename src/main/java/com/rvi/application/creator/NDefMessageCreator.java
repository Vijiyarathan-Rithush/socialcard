package com.rvi.application.creator;

import com.rvi.application.NDefEncoder;
import com.rvi.domain.NDefContent;
import com.rvi.domain.NDefMessage;
import com.rvi.domain.exception.NDefValueException;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds an NDEF message from an ordered sequence of typed values.
 *
 * Each call to {@link #add(com.rvi.domain.NDefContent)} appends one record. Build at least one value before calling {@link #build()}. This builder does not access hardware.
 *
 * <p>Example (with the corresponding SocialCard types imported):
 * <pre>{@code
 * NDefMessage message = new NDefMessageCreator()
 *         .add(new NDefUri("https://example.org"))
 *         .add(new NDefText("Welcome", "en"))
 *         .build();
 * }</pre>
 */
public final class NDefMessageCreator
{
    private final List<NDefContent> contents = new ArrayList<>();

    /**
     * Appends a content value to the message in insertion order.
     *
     * @param content the content value to append
     * @return this builder
     */
    public NDefMessageCreator add(final NDefContent content)
    {

        if (content == null)
        {
            throw new NDefValueException("NDEF content is missing");
        }

        contents.add(content);
        return this;
    }

    /**
     * Validates the collected values and creates an immutable result without accessing hardware.
     *
     * @return the validated value
     */
    public NDefMessage build()
    {
        return new NDefEncoder().encode(List.copyOf(contents));
    }
}
