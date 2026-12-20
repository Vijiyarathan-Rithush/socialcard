package com.rvi;

import com.rvi.application.creator.NDefMessageCreator;
import com.rvi.application.creator.NDefTextCreator;
import com.rvi.application.creator.NDefUriCreator;
import com.rvi.domain.NDefMessage;
import com.rvi.domain.NDefText;
import com.rvi.domain.NDefUri;
import com.rvi.service.IReaderService;
import com.rvi.service.ReaderService;

/**
 * Demonstrates writing and verifying a link and text record.
 *
 * The demo uses the configured reader name and replaces the tag's existing message. Review the reader and card before running it.
 */
public final class Main
{
    private static final String DEFAULT_READER_NAME = "ACS ACR122 0";

    /** Creates a demo instance for compatibility. Only {@link #main()} performs card I/O. */
    public Main()
    {
    }

    /**
     * Runs the demonstration using the configured reader. This replaces the card's existing message.
     */
    public static void main()
    {
        final String readerName = DEFAULT_READER_NAME;
        final NDefMessage message = createMessage();

        try (final IReaderService service = ReaderService.create(readerName))
        {
            service.connect();
            service.write(message);
            System.out.printf("Card written and verified: %d NDEF bytes%n", message.data().length);
        }
    }

    static NDefMessage createMessage()
    {
        final NDefUri website = new NDefUriCreator().uri("https://rithush.dev").build();
        final NDefText text = new NDefTextCreator().text("Welcome to my SocialCard").language("en").build();
        return new NDefMessageCreator().add(website).add(text).build();
    }
}
