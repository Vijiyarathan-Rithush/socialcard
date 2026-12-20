package com.rvi.service;

import com.rvi.application.CardRepositories;
import com.rvi.application.IReaderRepository;
import com.rvi.application.NDefEncoder;
import com.rvi.application.exception.CardCommunicationException;
import com.rvi.application.exception.ReaderServiceException;
import com.rvi.domain.NDefMessage;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import javax.smartcardio.Card;
import javax.smartcardio.CardException;
import javax.smartcardio.CardTerminal;
import javax.smartcardio.CardTerminals;
import javax.smartcardio.TerminalFactory;

/**
 * Creates and owns a PC/SC card connection for supported NFC profiles.
 *
 * Connection changes and I/O are serialized per service. Only one owned
 * connection per terminal name is allowed. An injected repository retains
 * responsibility for its connection, including failure recovery.
 *
 * <p>Use {@link #listReaders()} to discover exact reader names. A service is disconnected until {@link #connect()} is called. Supported profiles include NTAG215 and MIFARE Classic 1K. Keep the card in the field throughout an operation.
 *
 * <p>Example with the corresponding types imported
 * <pre>{@code
 * try (final IReaderService reader = ReaderService.create())
 * {
 *     reader.connect();
 *     System.out.println(reader.readURIs());
 * }
 * }</pre>
 */
public final class ReaderService implements IReaderService
{
    private static final Set<String> CONNECTED_READERS = ConcurrentHashMap.newKeySet();

    private final Supplier<CardTerminals> terminalProvider;
    private final CardTerminal selectedTerminal;
    private final String readerName;
    private final NDefEncoder encoder = new NDefEncoder();
    private IReaderRepository repository;
    private Card card;
    private String connectedReaderName;

    /**
     * Creates a disconnected service for the first available reader.
     */
    public ReaderService()
    {
        this(() -> TerminalFactory.getDefault().terminals(), null);
    }

    /**
     * Creates a service using an externally managed repository.
     *
     * @param repository the externally managed card repository
     */
    public ReaderService(final IReaderRepository repository)
    {
        if (repository == null)
        {
            throw new ReaderServiceException("Repository is missing");
        }

        this.repository = repository;
        this.terminalProvider = null;
        this.selectedTerminal = null;
        this.readerName = null;
    }

    ReaderService(final Supplier<CardTerminals> terminalProvider, final String readerName)
    {
        if (terminalProvider == null)
        {
            throw new ReaderServiceException("Terminal provider is missing");
        }

        this.terminalProvider = terminalProvider;
        this.selectedTerminal = null;
        this.readerName = readerName;
    }

    private ReaderService(final CardTerminal terminal)
    {
        this.selectedTerminal = Objects.requireNonNull(terminal, "Reader is missing");
        this.terminalProvider = null;
        this.readerName = null;
    }

    /**
     * Lists the exact names of available PC/SC readers without opening a card connection.
     *
     * @return an immutable list of reader names
     * @throws ReaderServiceException if the PC/SC provider cannot enumerate terminals
     */
    public static List<String> listReaders()
    {
        return listReaders(() -> TerminalFactory.getDefault().terminals());
    }

    static List<String> listReaders(final Supplier<CardTerminals> provider)
    {
        try
        {
            return provider.get().list().stream().map(CardTerminal::getName).toList();
        }
        catch (final CardException | IllegalStateException exception)
        {
            throw new ReaderServiceException("Could not list NFC readers; check the PC/SC service and reader driver", exception);
        }
    }

    /**
     * Creates a disconnected service for the first available reader.
     *
     * @return a new disconnected service
     */
    public static IReaderService create()
    {
        return new ReaderService();
    }

    /**
     * Creates a disconnected service for the named reader.
     *
     * @param readerName the exact PC/SC reader name
     * @throws ReaderServiceException if the name is missing or blank
     * @return a new disconnected service
     */
    public static IReaderService create(final String readerName)
    {
        if (readerName == null || readerName.isBlank())
        {
            throw new ReaderServiceException("Reader name is missing or blank");
        }

        return new ReaderService(() -> TerminalFactory.getDefault().terminals(), readerName);
    }

    /**
     * Creates a disconnected service for the terminal that reported a card event.
     *
     * @param terminal the PC/SC terminal to use
     * @return a new disconnected service
     */
    public static IReaderService createForTerminal(final CardTerminal terminal)
    {
        return new ReaderService(terminal);
    }

    /**
     * Opens a connection to the selected reader and identifies the supported card profile. Place the card on the reader first.
     * @throws com.rvi.application.exception.ReaderServiceException if the operation cannot be completed
     */
    @Override
    public synchronized void connect()
    {
        if (terminalProvider == null && selectedTerminal == null)
        {
            throw new ReaderServiceException("The supplied repository uses an externally managed connection");
        }

        if (card != null)
        {
            throw new ReaderServiceException("Service is already connected");
        }

        try
        {
            final CardTerminal terminal;

            if (selectedTerminal == null)
            {
                terminal = findTerminal();
            }
            else
            {
                terminal = selectedTerminal;
            }
            final String terminalName = terminal.getName();

            if (!CONNECTED_READERS.add(terminalName))
            {
                throw new ReaderServiceException("NFC reader is already in use: " + terminalName);
            }

            try
            {
                connect(terminal);
                connectedReaderName = terminalName;
            }
            finally
            {
                if (card == null)
                {
                    CONNECTED_READERS.remove(terminalName);
                }
            }
        }
        catch (final CardException | IllegalStateException exception)
        {
            throw new ReaderServiceException("Could not connect to the NFC card", exception);
        }
    }

    private void connect(final CardTerminal terminal) throws CardException
    {
        if (!terminal.isCardPresent())
        {
            throw new ReaderServiceException("Place a card on reader " + terminal.getName() + " before calling connect()");
        }

        final Card connected = terminal.connect("*");

        try
        {
            repository = CardRepositories.forCard(connected, terminal.getName());
            card = connected;
        }
        catch (final CardException | RuntimeException exception)
        {
            try
            {
                connected.disconnect(exception instanceof CardException);
            }
            catch (final CardException | RuntimeException cleanupFailure)
            {
                exception.addSuppressed(cleanupFailure);
            }

            throw new ReaderServiceException("Could not initialize the card connection: " + exception.getMessage(), exception);
        }
    }

    /**
     * Releases the owned connection. Repeated calls are safe.
     */
    @Override
    public synchronized void disconnect()
    {
        disconnect(false);
    }

    private void disconnect(final boolean reset)
    {
        if (card == null)
        {
            return;
        }

        try
        {
            card.disconnect(reset);
        }
        catch (final CardException | IllegalStateException exception)
        {
            throw new ReaderServiceException("Could not disconnect from the NFC card", exception);
        }
        finally
        {
            card = null;
            repository = null;
            CONNECTED_READERS.remove(connectedReaderName);
            connectedReaderName = null;
        }
    }

    /**
     * Encodes one absolute URI without accessing a reader.
     *
     * @param message an absolute URI including its scheme
     * @return the encoded NDEF message
     * @throws com.rvi.application.exception.NDefEncodingException if URI input is missing or invalid
     */
    @Override
    public NDefMessage encodeURI(final String message)
    {
        return encoder.encodeURI(message);
    }

    /**
     * Encodes absolute URIs in their supplied order without accessing a reader.
     *
     * @param urls the nonempty list of absolute URIs
     * @return the encoded NDEF message
     * @throws com.rvi.application.exception.NDefEncodingException if URI input is missing or invalid
     */
    @Override
    public NDefMessage encodeURIs(final List<String> urls)
    {
        return encoder.encodeURIs(urls);
    }

    /**
     * Reads and validates the NDEF message from the connected card.
     *
     * @return the validated message
     */
    @Override
    public synchronized NDefMessage read()
    {
        return execute(IReaderRepository::read, "Could not read the NFC card");
    }

    /**
     * {@inheritDoc}
     * A failed exchange releases the owned connection and reader reservation.
     *
     * @param message the validated NDEF message
     * @throws CardCommunicationException if communication or read-back fails
     * @throws ReaderServiceException if the card is unavailable or rejects the operation
     */
    @Override
    public synchronized void write(final NDefMessage message)
    {
        execute(target ->
        {
            target.write(message);
            return null;
        }, "Write was not verified. Inspect the card before writing again.");
    }

    /**
     * Explicitly initializes a factory-blank Classic 1K for public NDEF access, writes the supplied message and verifies it. This changes sector configuration. Use an owned test card and keep it on the reader until verification finishes.
     *
     * @param message the validated NDEF message
     * @throws CardCommunicationException if communication or read-back fails
     * @throws ReaderServiceException if the card is unavailable or rejects the operation
     */
    @Override
    public synchronized void initializeBlankClassic(final NDefMessage message)
    {
        execute(target ->
        {
            target.initializeBlankClassic(message);
            return null;
        }, "Classic initialization was not verified. Inspect the card before retrying.");
    }

    /**
     * Releases resources owned by this object.
     */
    @Override
    public void close()
    {
        disconnect();
    }

    @FunctionalInterface
    private interface CardOperation<T>
    {
        T perform(IReaderRepository target) throws CardException;
    }

    private <T> T execute(final CardOperation<T> operation, final String failureMessage)
    {
        if (repository == null)
        {
            throw new ReaderServiceException("Service is not connected. Call connect() first.");
        }

        try
        {
            return operation.perform(repository);
        }
        catch (final CardCommunicationException failure)
        {
            resetAfterFailure(failure);
            throw failure;
        }
        catch (final CardException cause)
        {
            final CardCommunicationException failure = new CardCommunicationException(failureMessage, cause);
            resetAfterFailure(failure);
            throw failure;
        }
    }

    private void resetAfterFailure(final CardCommunicationException failure)
    {
        try
        {
            disconnect(true);
        }
        catch (final RuntimeException cleanupFailure)
        {
            final Throwable primary = Objects.requireNonNullElse(failure.getCause(), failure);
            primary.addSuppressed(cleanupFailure);
        }
    }

    private CardTerminal findTerminal() throws CardException
    {
        final List<CardTerminal> terminals = terminalProvider.get().list();

        if (terminals.isEmpty())
        {
            throw new ReaderServiceException("No NFC reader was found; connect a PC/SC reader and check its driver and PC/SC service");
        }

        if (readerName == null)
        {
            return terminals.getFirst();
        }

        for (final CardTerminal terminal : terminals)
        {
            if (readerName.equals(terminal.getName()))
            {
                return terminal;
            }
        }

        throw new ReaderServiceException("NFC reader was not found: " + readerName);
    }
}
