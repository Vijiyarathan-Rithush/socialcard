package com.rvi.application;

import javax.smartcardio.CardException;
import javax.smartcardio.CardTerminal;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Reports card insertion and removal on one PC/SC terminal.
 *
 * The monitor runs callbacks on a background thread. Start it once and close it when finished. It does not open a card connection. A callback may still be running when close returns.
 *
 * <p>Example (with the corresponding SocialCard types imported):
 * <pre>{@code
 * try (ReaderMonitor monitor = new ReaderMonitor(terminal, listener))
 * {
 *     monitor.start();
 *     System.in.read();
 * }
 * }</pre>
 */
public final class ReaderMonitor implements AutoCloseable
{
    private final CardTerminal terminal;
    private final IReaderListener listener;

    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicBoolean running = new AtomicBoolean();
    private static final int TIMEOUT = 500;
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
     * Starts background polling. A monitor can be started only once.
     */
    public synchronized void start()
    {

        if (!started.compareAndSet(false, true))
        {
            throw new IllegalStateException("Monitor already started or closed");
        }
        running.set(true);
        executor.submit(this::monitor);
    }

    private void monitor()
    {
        try
        {
            while (running.get())
            {

                if (!terminal.waitForCardPresent(TIMEOUT))
                {
                    continue;
                }

                if (!running.get())
                {
                    return;
                }

                listener.onCardInserted(terminal);

                while (running.get())
                {

                    if (terminal.waitForCardAbsent(TIMEOUT))
                    {

                        if (running.get())
                        {
                            listener.onCardRemoved(terminal);
                        }
                        break;
                    }
                }

            }
        }
        catch (CardException | RuntimeException ex)
        {

            if (running.get())
            {
                listener.onError(ex);
            }
        }
        finally
        {
            running.set(false);
            executor.shutdown();
        }
    }

    /**
     * Releases resources owned by this object.
     */
    @Override
    public synchronized void close()
    {
        started.set(true);
        running.set(false);
        executor.shutdown();
    }
}
