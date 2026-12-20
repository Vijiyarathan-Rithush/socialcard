package com.rvi.application;

import javax.smartcardio.CardTerminal;

/**
 * Receives card presence and error notifications from a {@link ReaderMonitor}.
 *
 * Callbacks run on the monitor thread. Keep them short and dispatch UI updates to the UI thread. A card can be removed before a subsequent connection succeeds.
 */
public interface IReaderListener
{
    /**
     * Receives a card insertion event. The monitor has not opened a connection.
     *
     * @param terminal the terminal reporting the card
     */
    void onCardInserted(CardTerminal terminal);

    /**
     * Receives the removal event for the previously detected card.
     *
     * @param terminal the terminal reporting removal
     */
    void onCardRemoved(CardTerminal terminal);

    /**
     * Receives a polling or callback failure while the monitor is active.
     *
     * @param exception the failure that stopped monitoring
     */
    void onError(Exception exception);
}
