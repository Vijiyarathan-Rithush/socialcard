package com.rvi.application.creator;

import com.rvi.domain.NDefContact;

/**
 * Builds an immutable {@link com.rvi.domain.NDefContact}.
 *
 * Provide at least a first or last name. Optional fields are validated when the contact is built.
 *
 * <p>Example with the corresponding types imported
 * <pre>{@code
 * final NDefContact contact = new NDefContactCreator()
 *         .firstName("Alex").email("alex@example.org").build();
 * }</pre>
 */
public final class NDefContactCreator
{
    private String firstName;
    private String lastName;
    private String email;
    private String phone;
    private String website;

    /** Starts an empty contact. Set at least one name before calling {@link #build()}. */
    public NDefContactCreator()
    {
    }

    /**
     * Sets the optional first name.
     *
     * @param firstName the optional first name
     * @return this builder
     */
    public NDefContactCreator firstName(final String firstName)
    {
        this.firstName = firstName;
        return this;
    }

    /**
     * Sets the optional last name.
     *
     * @param lastName the optional last name
     * @return this builder
     */
    public NDefContactCreator lastName(final String lastName)
    {
        this.lastName = lastName;
        return this;
    }

    /**
     * Sets the optional email address.
     *
     * @param email the optional email address
     * @return this builder
     */
    public NDefContactCreator email(final String email)
    {
        this.email = email;
        return this;
    }

    /**
     * Sets the optional phone number.
     *
     * @param phone the optional phone number
     * @return this builder
     */
    public NDefContactCreator phone(final String phone)
    {
        this.phone = phone;
        return this;
    }

    /**
     * Sets the optional HTTP or HTTPS website.
     *
     * @param website the optional HTTP or HTTPS website
     * @return this builder
     */
    public NDefContactCreator website(final String website)
    {
        this.website = website;
        return this;
    }

    /**
     * Validates the collected values and creates an immutable result without accessing hardware.
     *
     * @return the validated value
     * @throws com.rvi.domain.exception.NDefValueException if the collected fields are invalid
     */
    public NDefContact build()
    {
        return new NDefContact(firstName, lastName, email, phone, website);
    }
}
