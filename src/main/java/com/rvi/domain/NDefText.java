package com.rvi.domain;

import com.rvi.domain.exception.NDefValueException;

import java.nio.charset.StandardCharsets;
import java.util.IllformedLocaleException;
import java.util.Locale;

/**
 * A nonempty UTF-8 text record with a BCP 47 language tag.
 *
 * @param text the text content
 * @param language the BCP 47 language tag
 */
public record NDefText(String text, String language) implements NDefContent
{
    /**
     * Validates the supplied fields.
     *
     * @throws NDefValueException if the text is empty or malformed, or the language tag is invalid or exceeds 63 ASCII bytes
     */
    public NDefText
    {
        if (text == null || text.isEmpty())
        {
            throw new NDefValueException("Text is missing or empty");
        }

        if (!StandardCharsets.UTF_8.newEncoder().canEncode(text))
        {
            throw new NDefValueException("Text must contain valid Unicode");
        }

        if (language == null || language.isEmpty() || language.length() > 63 || !language.matches("[A-Za-z0-9-]+"))
        {
            throw new NDefValueException("Expected an ASCII language tag of at most 63 bytes");
        }

        try
        {
            new Locale.Builder().setLanguageTag(language).build();
        }
        catch (final IllformedLocaleException exception)
        {
            throw new NDefValueException("Invalid language tag", exception);
        }
    }
}
