package com.rvi.application;


import com.rvi.domain.NDefMessage;
import com.rvi.service.IReaderService;
import com.rvi.service.ReaderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.smartcardio.CardTerminal;
import java.util.Objects;


public final class ReaderListener implements IReaderListener
{
    private static final Logger LOGGER = LoggerFactory.getLogger(ReaderListener.class);
    private final NDefMessage message;

    public ReaderListener(NDefMessage message)
    {
        this.message = Objects.requireNonNull(message, "NDEF message must not be null");
    }

    @Override
    public void onCardInserted(final CardTerminal terminal)
    {
        try (final IReaderService service = ReaderService.createForTerminal(terminal))
        {
            service.connect();
            service.write(message);
            LOGGER.info("Card written and verified");
        }
        catch (RuntimeException exception)
        {
            onError(exception);
        }
    }

    @Override
    public void onCardRemoved(final CardTerminal terminal)
    {
        LOGGER.info("Card removed");
    }

    @Override
    public void onError(final Exception exception)
    {
        LOGGER.error("Reader operation failed", exception);
    }
}
