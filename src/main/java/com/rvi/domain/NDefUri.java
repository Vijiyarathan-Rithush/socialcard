package com.rvi.domain;

import com.rvi.domain.exception.NDefValueException;

import java.net.URI;
import java.net.URISyntaxException;

/**
 * Creates an exception describing the failure.
 *
 * @param uri the absolute URI to write
 */
public record NDefUri(String uri) implements NDefContent
{
    public NDefUri
    {

        if (uri == null || uri.isBlank())
        {
            throw new NDefValueException("URI is missing or blank");
        }

        try
        {
            final URI parsed = new URI(uri.strip());

            if (!parsed.isAbsolute() || parsed.getRawSchemeSpecificPart().isEmpty())
            {
                throw new NDefValueException("URI scheme is missing; use e.g. https://www.example.com or tel:+41791234567");
            }

            if ("http".equalsIgnoreCase(parsed.getScheme()) || "https".equalsIgnoreCase(parsed.getScheme()))
            {

                if (parsed.getHost() == null || parsed.getUserInfo() != null)
                {
                    throw new NDefValueException("Expected a web URI with a host and without user information");
                }
            }

            uri = parsed.toASCIIString();
        }
        catch (URISyntaxException exception)
        {
            throw new NDefValueException("Invalid URI; include a scheme and encode spaces as %20", exception);
        }
    }
}
