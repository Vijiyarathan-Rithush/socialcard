package com.rvi.application;

import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.smartcardio.CardException;
import javax.smartcardio.CardTerminal;

/**
 * Reports card insertion and removal on one PC/SC terminal.
 *
 * The monitor runs callbacks on a background thread. Start it once and close it when finished. It does not open a card connection. A callback may still be running when close returns.
 *
 * <p>Given a terminal and an {@link IReaderListener}, monitor until input arrives.
 * <pre>{@code
 * try (final ReaderMonitor monitor = new ReaderMonitor(terminal, listener))
 * {
 *     monitor.start();
 *     System.in.read();
 * }
 * }</pre>
 */
public final class ReaderMonitor implements AutoCloseable
{
    private static final int POLL_TIMEOUT_MILLIS = 500;

    private final CardTerminal terminal;
    private final IReaderListener listener;

    private boolean started;
    private volatile boolean running;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    /**
     * Creates a monitor for one terminal and listener.
     *
     * @param terminal the PC/SC terminal to use
     * @param listener the callback listener for card events
     */
    public ReaderMonitor(final CardTerminal terminal, final IReaderListener listener)
    {
        this.terminal = Objects.requireNonNull(terminal);
        this.listener = Objects.requireNonNull(listener);
    }

    /**
     * Starts background polling. A polling or callback failure ends monitoring.
     *
     * @throws IllegalStateException if the monitor has already started or closed
     */
    public synchronized void start()
    {
        if (started)
        {
            throw new IllegalStateException("Monitor already started or closed");
        }
        started = true;
        running = true;
        executor.submit(this::monitor);
    }

    private void monitor()
    {
        try
        {
            while (running)
            {
                if (!terminal.waitForCardPresent(POLL_TIMEOUT_MILLIS))
                {
                    continue;
                }

                if (!running)
                {
                    return;
                }

                listener.onCardInserted(terminal);

                while (running)
                {
                    if (terminal.waitForCardAbsent(POLL_TIMEOUT_MILLIS))
                    {
                        if (running)
                        {
                            listener.onCardRemoved(terminal);
                        }
                        break;
                    }
                }
            }
        }
        catch (final CardException | RuntimeException ex)
        {
            if (running)
            {
                listener.onError(ex);
            }
        }
        finally
        {
            running = false;
            executor.shutdown();
        }
    }

    /**
     * Requests shutdown without waiting for an active poll or callback to return.
     */
    @Override
    public synchronized void close()
    {
        started = true;
        running = false;
        executor.shutdown();
    }
}
