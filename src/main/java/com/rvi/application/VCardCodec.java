package com.rvi.application;

import com.rvi.domain.NDefContact;
import com.rvi.domain.exception.NDefMessageException;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Converts the supported text/vcard payload between bytes and its typed value. */
final class VCardCodec
{
    static final String MIME_TYPE = "text/vcard";

    private VCardCodec()
    {
    }

    static byte[] encode(final NDefContact value)
    {
        final StringBuilder text = new StringBuilder();
        appendLine(text, "BEGIN:VCARD");
        appendLine(text, "VERSION:4.0");
        appendLine(text, "FN:" + escape(value.firstName() + " " + value.lastName()).strip());
        appendLine(text, "N:" + escapeComponent(value.lastName()) + ";" + escapeComponent(value.firstName()) + ";;;");

        if (!value.email().isEmpty())
        {
            appendLine(text, "EMAIL:" + escape(value.email()));
        }

        if (!value.phone().isEmpty())
        {
            appendLine(text, "TEL;VALUE=text:" + escape(value.phone()));
        }

        if (!value.website().isEmpty())
        {
            appendLine(text, "URL:" + value.website());
        }

        appendLine(text, "END:VCARD");

        return text.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String escape(final String value)
    {
        return value.replace("\\", "\\\\").replace("\r\n", "\n").replace("\r", "\n").replace("\n", "\\n").replace(",", "\\,");
    }

    private static String escapeComponent(final String value)
    {
        return escape(value).replace(";", "\\;");
    }

    private static void appendLine(final StringBuilder output, final String line)
    {
        int octets = 0;

        for (int index = 0; index < line.length();)
        {
            final int codePoint = line.codePointAt(index);
            index += Character.charCount(codePoint);
            final int bytes = utf8Length(codePoint);

            if (octets + bytes > 75)
            {
                output.append("\r\n ");
                octets = 1;
            }

            output.appendCodePoint(codePoint);
            octets += bytes;
        }

        output.append("\r\n");
    }

    private static int utf8Length(final int codePoint)
    {
        if (codePoint <= 0x7F)
        {
            return 1;
        }
        if (codePoint <= 0x7FF)
        {
            return 2;
        }
        if (codePoint <= 0xFFFF)
        {
            return 3;
        }
        return 4;
    }

    static NDefContact decode(final byte[] data)
    {
        final String payload = NDefDecoder.utf8(data);
        final String unfolded = payload.replaceAll("\\r?\\n[ \\t]", "");
        final String[] lines = unfolded.split("\\r?\\n");

        if (lines.length < 4 || !lines[0].equalsIgnoreCase("BEGIN:VCARD")
                || !lines[1].equalsIgnoreCase("VERSION:4.0")
                || !lines[lines.length - 1].equalsIgnoreCase("END:VCARD"))
        {
            throw new NDefMessageException("Expected BEGIN, VERSION and END in vCard 4.0 order");
        }

        final Map<String, String> fields = new HashMap<>();

        for (int index = 2; index < lines.length - 1; index++)
        {
            final String line = lines[index];
            final int colon = line.indexOf(':');

            if (colon < 1 || line.indexOf('\r') >= 0)
            {
                throw new NDefMessageException("Invalid vCard property");
            }
            final String key = line.substring(0, colon).toUpperCase(Locale.ROOT);
            final String value = line.substring(colon + 1);

            if (!List.of("FN", "N", "EMAIL", "TEL;VALUE=TEXT", "URL").contains(key)
                    || fields.putIfAbsent(key, value) != null)
            {
                throw new NDefMessageException("Unsupported or duplicate vCard property");
            }
        }

        if (unescape(fields.getOrDefault("FN", "")).isBlank())
        {
            throw new NDefMessageException("Expected a vCard 4.0 with a formatted name");
        }
        final List<String> names = splitEscaped(fields.getOrDefault("N", ""));

        if (names.size() != 5 || !names.get(2).isEmpty() || !names.get(3).isEmpty() || !names.get(4).isEmpty())
        {
            throw new NDefMessageException("Expected a vCard structured first and last name only");
        }
        return new NDefContact(names.get(1), names.get(0), unescape(fields.getOrDefault("EMAIL", "")),
                unescape(fields.getOrDefault("TEL;VALUE=TEXT", "")), fields.getOrDefault("URL", ""));
    }

    private static List<String> splitEscaped(final String value)
    {
        final List<String> parts = new ArrayList<>();
        final StringBuilder part = new StringBuilder();
        boolean escaped = false;
        for (final char character : value.toCharArray())
        {
            if (!escaped && character == ';')
            {
                parts.add(unescape(part.toString()));
                part.setLength(0);
                continue;
            }
            part.append(character);

            if (escaped)
            {
                escaped = false;
            }
            else if (character == '\\')
            {
                escaped = true;
            }
        }
        parts.add(unescape(part.toString()));
        return parts;
    }

    private static String unescape(final String value)
    {
        final StringBuilder output = new StringBuilder();
        boolean escaped = false;
        for (final char character : value.toCharArray())
        {
            if (escaped)
            {
                if (character != 'n' && character != 'N' && character != '\\' && character != ',' && character != ';')
                {
                    throw new NDefMessageException("Unsupported vCard escape");
                }

                if (character == 'n' || character == 'N')
                {
                    output.append('\n');
                }
                else
                {
                    output.append(character);
                }
                escaped = false;
            }
            else if (character == '\\')
            {
                escaped = true;
            }
            else
            {
                output.append(character);
            }
        }
        if (escaped)
        {
            throw new NDefMessageException("Incomplete vCard escape");
        }

        return output.toString();
    }
}
