package com.rvi.application;

import com.rvi.domain.NDefMessage;
import com.rvi.service.IReaderService;
import com.rvi.service.ReaderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import javax.smartcardio.CardTerminal;

/**
 * A listener that writes a supplied NDEF message when a card is inserted.
 *
 * Use with {@link ReaderMonitor} for automatic writes. Each insertion can replace existing content or initialize a factory-blank Classic 1K. Errors are logged through SLF4J.
 */
public final class ReaderListener implements IReaderListener
{
    private static final Logger LOGGER = LoggerFactory.getLogger(ReaderListener.class);
    private final NDefMessage message;

    /**
     * Creates a listener that writes the supplied message on insertion.
     *
     * @param message the validated NDEF message
     */
    public ReaderListener(final NDefMessage message)
    {
        this.message = Objects.requireNonNull(message, "NDEF message must not be null");
    }

    /**
     * Connects to the terminal, writes the configured message and closes the service. Failures are logged.
     *
     * @param terminal the PC/SC terminal to use
     */
    @Override
    public void onCardInserted(final CardTerminal terminal)
    {
        try (final IReaderService service = ReaderService.createForTerminal(terminal))
        {
            service.connect();
            service.write(message);
            LOGGER.info("Card written and verified");
        }
        catch (final RuntimeException exception)
        {
            onError(exception);
        }
    }

    /**
     * Handles removal of the previously detected card.
     *
     * @param terminal the PC/SC terminal to use
     */
    @Override
    public void onCardRemoved(final CardTerminal terminal)
    {
        LOGGER.info("Card removed");
    }

    /**
     * Handles a reader or callback failure.
     *
     * @param exception the failure being reported
     */
    @Override
    public void onError(final Exception exception)
    {
        LOGGER.error("Reader operation failed", exception);
    }
}
