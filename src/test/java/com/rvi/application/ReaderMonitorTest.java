package com.rvi.application;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.smartcardio.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReaderMonitorTest
{
    @Test
    void closingSuppressesShutdownFailureAndPreventsStartingAgain() throws Exception
    {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch exited = new CountDownLatch(1);
        final AtomicReference<Exception> received = new AtomicReference<>();
        final CardTerminal terminal = new CardTerminal()
        {
            @Override
            public String getName()
            {
                return "test";
            }

            @Override
            public Card connect(final String protocol)
            {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean isCardPresent()
            {
                return false;
            }

            @Override
            public boolean waitForCardPresent(final long timeout) throws CardException
            {
                entered.countDown();
                try
                {
                    release.await(3, TimeUnit.SECONDS);
                }
                catch (final InterruptedException exception)
                {
                    Thread.currentThread().interrupt();
                }
                finally
                {
                    exited.countDown();
                }
                throw new CardException("Closing");
            }

            @Override
            public boolean waitForCardAbsent(final long timeout)
            {
                return true;
            }
        };
        final ReaderMonitor monitor = new ReaderMonitor(terminal, new IReaderListener()
        {
            @Override
            public void onCardInserted(final CardTerminal value)
            {
                fail("Unexpected insertion");
            }

            @Override
            public void onCardRemoved(final CardTerminal value)
            {
                fail("Unexpected removal");
            }

            @Override
            public void onError(final Exception exception)
            {
                received.set(exception);
            }
        });
        try
        {
            monitor.start();
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            monitor.close();
            release.countDown();
            assertTrue(exited.await(3, TimeUnit.SECONDS));
            assertThrows(IllegalStateException.class, monitor::start);
            assertNull(received.get());
        }
        finally
        {
            monitor.close();
            release.countDown();
        }
        final ReaderMonitor neverStarted = new ReaderMonitor(terminal, new ReaderListener(new NDefEncoder().encodeURI("https://example.com")));
        neverStarted.close();
        assertThrows(IllegalStateException.class, neverStarted::start);
    }

    @Test
    void reportsPresenceInOrderAndForwardsRemovalCallbackFailure() throws Exception
    {
        final List<String> events = new ArrayList<>();
        final IllegalStateException failure = new IllegalStateException("Removal callback failed");
        final CountDownLatch reported = new CountDownLatch(1);
        final AtomicReference<Exception> received = new AtomicReference<>();
        final CardTerminal terminal = new CardTerminal()
        {
            @Override
            public String getName()
            {
                return "Test reader";
            }

            @Override
            public Card connect(final String protocol)
            {
                throw new AssertionError("Unexpected connection");
            }

            @Override
            public boolean isCardPresent()
            {
                return true;
            }

            @Override
            public boolean waitForCardPresent(final long timeout)
            {
                return true;
            }

            @Override
            public boolean waitForCardAbsent(final long timeout)
            {
                return true;
            }
        };
        final IReaderListener listener = new IReaderListener()
        {
            @Override
            public void onCardInserted(final CardTerminal value)
            {
                events.add("insert " + value.getName());
            }

            @Override
            public void onCardRemoved(final CardTerminal value)
            {
                events.add("remove " + value.getName());
                throw failure;
            }

            @Override
            public void onError(final Exception exception)
            {
                received.set(exception);
                reported.countDown();
            }
        };
        try (final ReaderMonitor monitor = new ReaderMonitor(terminal, listener))
        {
            monitor.start();
            assertTrue(reported.await(3, TimeUnit.SECONDS));
            assertSame(failure, received.get());
            assertEquals(List.of("insert Test reader", "remove Test reader"), events);
            assertThrows(IllegalStateException.class, monitor::start);
        }
    }

    @Test
    void forwardsPollingFailureAndStops() throws Exception
    {
        final CardException failure = new CardException("Reader unplugged");
        final CountDownLatch reported = new CountDownLatch(1);
        final AtomicReference<Exception> received = new AtomicReference<>();
        final CardTerminal terminal = new CardTerminal()
        {
            @Override
            public String getName()
            {
                return "test";
            }

            @Override
            public Card connect(final String protocol)
            {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean isCardPresent()
            {
                return false;
            }

            @Override
            public boolean waitForCardPresent(final long timeout) throws CardException
            {
                throw failure;
            }

            @Override
            public boolean waitForCardAbsent(final long timeout)
            {
                return true;
            }
        };
        try (final ReaderMonitor monitor = new ReaderMonitor(terminal, new IReaderListener()
        {
            @Override
            public void onCardInserted(final CardTerminal value)
            {
                fail("Unexpected insertion");
            }

            @Override
            public void onCardRemoved(final CardTerminal value)
            {
                fail("Unexpected removal");
            }

            @Override
            public void onError(final Exception exception)
            {
                received.set(exception);
                reported.countDown();
            }
        }))
        {
            monitor.start();
            assertTrue(reported.await(3, TimeUnit.SECONDS));
            assertSame(failure, received.get());
            assertThrows(IllegalStateException.class, monitor::start);
        }
    }
}
