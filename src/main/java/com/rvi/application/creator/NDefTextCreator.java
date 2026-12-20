package com.rvi.application.creator;

import com.rvi.domain.NDefText;

/**
 * Builds an immutable {@link com.rvi.domain.NDefText}.
 *
 * The default language is {@code en}. Set another valid language tag before building if needed.
 *
 * <p>Example (with the corresponding SocialCard types imported):
 * <pre>{@code
 * NDefText text = new NDefTextCreator().text("Bonjour").language("fr").build();
 * }</pre>
 */
public final class NDefTextCreator
{
    private String text;
    private String language = "en";

    /**
     * Sets the nonempty text content.
     *
     * @param text the text content
     * @return this builder
     */
    public NDefTextCreator text(final String text)
    {
        this.text = text;
        return this;
    }

    /**
     * Sets the BCP 47 language tag. The default is en.
     *
     * @param language the BCP 47 language tag
     * @return this builder
     */
    public NDefTextCreator language(final String language)
    {
        this.language = language;
        return this;
    }

    /**
     * Validates the collected values and creates an immutable result without accessing hardware.
     *
     * @return the validated value
     */
    public NDefText build()
    {
        return new NDefText(text, language);
    }
}
