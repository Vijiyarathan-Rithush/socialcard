package com.rvi.service;

import com.rvi.application.IReaderRepository;
import com.rvi.application.NDefEncoder;
import com.rvi.application.CardRepositories;
import com.rvi.application.exception.ReaderServiceException;
import com.rvi.domain.NDefMessage;

import javax.smartcardio.Card;
import javax.smartcardio.CardException;
import javax.smartcardio.CardTerminal;
import javax.smartcardio.CardTerminals;
import javax.smartcardio.TerminalFactory;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Creates and owns a PC/SC card connection for supported NFC profiles.
 *
 * Use {@link #listReaders()} to discover exact reader names. A service is disconnected until {@link #connect()} is called. Supported profiles include NTAG215 and MIFARE Classic 1K. Keep the card in the field throughout an operation.
 *
 * <p>Example (with the corresponding SocialCard types imported):
 * <pre>{@code
 * try (IReaderService reader = ReaderService.create())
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
        catch (CardException | IllegalStateException exception)
        {
            throw new ReaderServiceException("Could not list NFC readers; check the PC/SC service and reader driver", exception);
        }
    }

    /**
     * Creates a disconnected service for the first available reader or the named reader.
     *
     * @return a new disconnected service
     */
    public static IReaderService create()
    {
        return new ReaderService();
    }

    /**
     * Creates a disconnected service for the first available reader or the named reader.
     *
     * @param readerName the exact PC/SC reader name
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
        catch (CardException | IllegalStateException exception)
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
        catch (CardException | RuntimeException exception)
        {
            try
            {
                connected.disconnect(exception instanceof CardException);
            }
            catch (CardException | RuntimeException cleanupFailure)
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
        catch (CardException | IllegalStateException exception)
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
     * @param message the validated NDEF message
     * @return the encoded NDEF message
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
        requireRepository();

        try
        {
            return repository.read();
        }
        catch (CardException exception)
        {
            throw connectionFailure("Could not read the NFC card", exception);
        }
    }

    /**
     * Replaces the mapped NDEF message and verifies it by reading it back. An interrupted write can leave changed bytes. Reconnect and inspect the card before retrying.
     *
     * @param message the validated NDEF message
     * @throws com.rvi.application.exception.ReaderServiceException if the operation cannot be completed
     */
    @Override
    public synchronized void write(final NDefMessage message)
    {
        requireRepository();

        try
        {
            repository.write(message);
        }
        catch (CardException exception)
        {
            throw connectionFailure("Write was not verified; inspect the card before writing again", exception);
        }
    }

    /**
     * Explicitly initializes a factory-blank Classic 1K for public NDEF access, writes the supplied message and verifies it. This changes sector configuration. Use an owned test card and keep it on the reader until verification finishes.
     *
     * @param message the validated NDEF message
     * @throws com.rvi.application.exception.ReaderServiceException if the operation cannot be completed
     */
    @Override
    public synchronized void initializeBlankClassic(final NDefMessage message)
    {
        requireRepository();
        try
        {
            repository.initializeBlankClassic(message);
        }
        catch (CardException exception)
        {
            throw connectionFailure("Classic initialization was not verified. Inspect the card before retrying.", exception);
        }
    }

    /**
     * Releases resources owned by this object.
     */
    @Override
    public void close()
    {
        disconnect();
    }

    private ReaderServiceException connectionFailure(final String message, final CardException cause)
    {
        try
        {
            disconnect(true);
        }
        catch (RuntimeException cleanupFailure)
        {
            cause.addSuppressed(cleanupFailure);
        }
        return new ReaderServiceException(message, cause);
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

    private void requireRepository()
    {

        if (repository == null)
        {
            throw new ReaderServiceException("Service is not connected; call connect() first");
        }
    }
}
