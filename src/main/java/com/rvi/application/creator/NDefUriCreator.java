package com.rvi.application.creator;

import com.rvi.domain.NDefUri;

/**
 * Collects a URI before creating an immutable {@link com.rvi.domain.NDefUri}.
 *
 * Supply an absolute URI including its scheme. Validation occurs when {@link #build()} is called.
 *
 * <p>Example with the corresponding types imported
 * <pre>{@code
 * final NDefUri link = new NDefUriCreator().uri("https://example.org").build();
 * }</pre>
 */
public final class NDefUriCreator
{
    private String uri;

    /** Starts an empty URI builder. Set an absolute URI before calling {@link #build()}. */
    public NDefUriCreator()
    {
    }

    /**
     * Sets the absolute URI, including its scheme.
     *
     * @param uri the absolute URI to write
     * @return this builder
     */
    public NDefUriCreator uri(final String uri)
    {
        this.uri = uri;
        return this;
    }

    /**
     * Validates the collected values and creates an immutable result without accessing hardware.
     *
     * @return the validated value
     * @throws com.rvi.domain.exception.NDefValueException if the collected fields are invalid
     */
    public NDefUri build()
    {
        return new NDefUri(uri);
    }
}
