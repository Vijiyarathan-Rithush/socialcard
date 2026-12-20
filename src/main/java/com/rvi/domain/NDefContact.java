package com.rvi.domain;

import com.rvi.domain.exception.NDefValueException;

import java.nio.charset.StandardCharsets;

/**
 * A vCard 4.0 contact with a first or last name. Missing optional fields become empty strings.
 *
 * @param firstName the optional first name
 * @param lastName the optional last name
 * @param email the optional email address
 * @param phone the optional phone number
 * @param website the optional HTTP or HTTPS website
 */
public record NDefContact(String firstName, String lastName, String email, String phone, String website) implements NDefContent
{
    /**
     * Validates the supplied fields.
     *
     * @throws NDefValueException if both names are blank or a field is malformed
     */
    public NDefContact
    {
        firstName = optional(firstName).replace("\r\n", "\n").replace('\r', '\n');
        lastName = optional(lastName).replace("\r\n", "\n").replace('\r', '\n');
        email = optional(email);
        phone = optional(phone);
        website = optional(website);

        if (firstName.isBlank() && lastName.isBlank())
        {
            throw new NDefValueException("A contact name is required");
        }

        if (!email.isEmpty() && !email.matches("[^\\s@]+@[^\\s@]+"))
        {
            throw new NDefValueException("Invalid contact email");
        }

        if (!phone.isEmpty() && (!phone.matches("[+0-9() .-]+") || !phone.matches(".*[0-9].*")))
        {
            throw new NDefValueException("Invalid contact phone number");
        }

        if (!website.isEmpty())
        {
            website = new NDefUri(website).uri();

            if (!website.regionMatches(true, 0, "https://", 0, 8) && !website.regionMatches(true, 0, "http://", 0, 7))
            {
                throw new NDefValueException("Contact website must use HTTP or HTTPS");
            }
        }
    }

    private static String optional(final String value)
    {
        if (value == null)
        {
            return "";
        }

        if (!StandardCharsets.UTF_8.newEncoder().canEncode(value))
        {
            throw new NDefValueException("Contact fields must contain valid Unicode");
        }

        return value.strip();
    }
}
