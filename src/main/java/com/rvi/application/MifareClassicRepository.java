package com.rvi.application;

import com.rvi.application.exception.CardCapacityException;
import com.rvi.application.exception.ReaderServiceException;
import com.rvi.domain.NDefMessage;

import javax.smartcardio.Card;
import javax.smartcardio.CardChannel;
import javax.smartcardio.CardException;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;
import java.util.Arrays;
import java.util.HexFormat;

/** NXP AN1304 mapping for Classic 1K cards, over ACR122U storage commands. */
final class MifareClassicRepository implements IReaderRepository
{
    private static final int BLOCK_BYTES = 16;
    private static final int BLOCKS_PER_SECTOR = 4;
    private static final int DATA_BLOCKS_PER_SECTOR = 3;
    private static final int ACS_CLASS = 0xFF;
    private static final int LOAD_KEY_INSTRUCTION = 0x82;
    private static final int AUTHENTICATE_INSTRUCTION = 0x86;
    private static final int READ_BINARY_INSTRUCTION = 0xB0;
    private static final int UPDATE_BINARY_INSTRUCTION = 0xD6;
    private static final int SUCCESS_STATUS = 0x9000;
    private static final int AUTHENTICATION_FAILED_STATUS = 0x6300;
    private static final int NO_DATA_BYTES = 0;
    private static final int DIRECTORY_AUTHENTICATION_BLOCK = 1;
    private static final int VOLATILE_SLOT = 0;
    private static final byte KEY_A = 0x60;
    private static final byte[] DIRECTORY_KEY = HexFormat.of().parseHex("a0a1a2a3a4a5");
    private static final byte[] NFC_KEY = HexFormat.of().parseHex("d3f7d3f7d3f7");

    private static final int SECTORS_1K = 16;
    private static final int NFC_BYTES = (SECTORS_1K - 1) * DATA_BLOCKS_PER_SECTOR * BLOCK_BYTES;
    private static final byte[] TRANSPORT_KEY = HexFormat.of().parseHex("ffffffffffff");
    // Access bits + GPB and readable Key B in factory transport configuration (Key A is masked).
    private static final byte[] TRANSPORT_TAIL = HexFormat.of().parseHex("ff078069ffffffffffff");
    private static final byte[] EMPTY_BLOCK = new byte[BLOCK_BYTES];
    private static final byte[] FF_BLOCK = HexFormat.of().parseHex("ffffffffffffffffffffffffffffffff");

    private final Card card;
    private final CardChannel channel;
    private boolean invalidated;

    MifareClassicRepository(final Card card, final CardChannel channel)
    {
        this.card = card;
        this.channel = channel;
    }

    @Override
    public synchronized NDefMessage read() throws CardException
    {
        return exclusively(() -> ClassicTlv.read(inspect(false).memory()));
    }

    @Override
    public synchronized void write(final NDefMessage message) throws CardException
    {

        if (message == null)
        {
            throw new ReaderServiceException("NDEF message is missing");
        }
        exclusively(() ->
        {
            load(DIRECTORY_KEY);
            final ResponseAPDU directoryAuthentication = send(
                    authenticationCommand(DIRECTORY_AUTHENTICATION_BLOCK),
                    "authenticate sector 0");
            final Snapshot before;

            if (isAuthenticationFailure(directoryAuthentication))
            {
                initializeCheckedBlank(message);
                return null;
            }
            requireSuccess(directoryAuthentication, NO_DATA_BYTES, "authenticate sector 0");
            before = inspectAuthenticatedDirectory(true);
            ClassicTlv.write(before.memory(), message, (logical, data) ->
            {
                final int physical = before.layout().block(logical);
                authenticate(physical);
                writeBlock(physical, data);
            });
            verify(before, message);
            return null;
        });
    }

    private static boolean isAuthenticationFailure(final ResponseAPDU response)
    {
        return response.getSW() == AUTHENTICATION_FAILED_STATUS && response.getNr() == NO_DATA_BYTES;
    }

    @Override
    public synchronized void initializeBlankClassic(final NDefMessage message) throws CardException
    {
        exclusively(() ->
        {
            initializeCheckedBlank(message);
            return null;
        });
    }

    // Caller holds exclusive access on this connection throughout detection, update and verification.
    private void initializeCheckedBlank(final NDefMessage message) throws CardException
    {
        final byte[] encoded = new TlvEncoder().encode(message);
        // An exact-fit TLV can omit the final terminator (AN1304).

        if (encoded.length - 1 > NFC_BYTES)
        {
            throw new CardCapacityException(encoded.length - 1, NFC_BYTES);
        }

        final byte[] original;
        try
        {
            original = inspectFactoryCard();
        }
        catch (CardException failure)
        {
            throw new CardException("Factory-card check failed before any block was written", failure);
        }
        final byte[] desired = original.clone();
        System.arraycopy(encoded, 0, desired, 0, Math.min(encoded.length, NFC_BYTES));
        final byte[] directory = new byte[2 * BLOCK_BYTES];
        for (int sector = 1; sector < SECTORS_1K; sector++)
        {
            directory[2 * sector] = 0x03;
            directory[2 * sector + 1] = (byte) 0xE1;
        }
        directory[0] = (byte) ClassicLayout.crc(directory, 1);
        // AN1304 Annex D, writable mapping. Keep the factory card's existing Key B.
        final byte[] directoryTrailer = formattedTrailer(DIRECTORY_KEY, "787788c1");
        final byte[] nfcTrailer = formattedTrailer(NFC_KEY, "7f078840");
        final ClassicLayout layout = ClassicLayout.parse(directory, directoryTrailer);
        for (int sector = 1; sector < SECTORS_1K; sector++)
        {
            final int first = sector * BLOCKS_PER_SECTOR;
            authenticate(first);
            for (int offset = 0; offset < DATA_BLOCKS_PER_SECTOR; offset++)
            {
                final int start = ((sector - 1) * DATA_BLOCKS_PER_SECTOR + offset) * BLOCK_BYTES;

                if (!Arrays.equals(original, start, start + BLOCK_BYTES, desired, start, start + BLOCK_BYTES))
                {
                    writeBlock(first + offset, Arrays.copyOfRange(desired, start, start + BLOCK_BYTES));
                }
            }
            writeBlock(first + DATA_BLOCKS_PER_SECTOR, nfcTrailer);
        }

        // Publish the directory only after all NFC sectors have been prepared.
        authenticate(1);
        writeBlock(1, Arrays.copyOf(directory, BLOCK_BYTES));
        writeBlock(2, Arrays.copyOfRange(directory, BLOCK_BYTES, directory.length));
        writeBlock(3, directoryTrailer);
        verify(new Snapshot(layout, desired), message);
    }

    private byte[] inspectFactoryCard() throws CardException
    {
        final byte[] memory = new byte[NFC_BYTES];
        load(TRANSPORT_KEY);
        for (int sector = 0; sector < SECTORS_1K; sector++)
        {
            final int first = sector * BLOCKS_PER_SECTOR;
            final int trailer = first + DATA_BLOCKS_PER_SECTOR;
            final int firstData;

            if (sector == 0)
            {
                firstData = 1;
            }
            else
            {
                firstData = first;
            }
            authenticate(firstData);
            final byte[] permissions = readBlock(trailer);

            if (!Arrays.equals(permissions, 6, BLOCK_BYTES, TRANSPORT_TAIL, 0, TRANSPORT_TAIL.length))
            {
                throw new ReaderServiceException("Sector " + sector + " is not in factory transport configuration");
            }
            for (int block = firstData; block < trailer; block++)
            {
                final byte[] data = readBlock(block);

                if (!Arrays.equals(data, EMPTY_BLOCK) && !Arrays.equals(data, FF_BLOCK))
                {
                    throw new ReaderServiceException("Card is not blank at block " + block + ". No initialization started.");
                }

                if (sector > 0)
                {
                    final int logical = (sector - 1) * DATA_BLOCKS_PER_SECTOR + block - first;
                    System.arraycopy(data, 0, memory, logical * BLOCK_BYTES, BLOCK_BYTES);
                }
            }
        }
        return memory;
    }

    private static byte[] formattedTrailer(final byte[] keyA, final String accessAndGpb)
    {
        final byte[] trailer = Arrays.copyOf(keyA, BLOCK_BYTES);
        System.arraycopy(HexFormat.of().parseHex(accessAndGpb), 0, trailer, 6, 4);
        System.arraycopy(TRANSPORT_KEY, 0, trailer, 10, 6);
        return trailer;
    }

    private void writeBlock(final int block, final byte[] data) throws CardException
    {
        exchange(new CommandAPDU(ACS_CLASS, UPDATE_BINARY_INSTRUCTION, NO_DATA_BYTES, block, data),
                NO_DATA_BYTES, "update block " + block);
    }

    @FunctionalInterface
    private interface Operation<T>
    {
        T perform() throws CardException;
    }

    private <T> T exclusively(final Operation<T> operation) throws CardException
    {
        try (final ExclusiveAccess ignored = acquire())
        {
            return operation.perform();
        }
        catch (RuntimeException validationFailure)
        {
            // A failed endExclusive can be suppressed by an earlier format/permission exception.

            if (invalidated)
            {
                throw new CardException("Classic connection failed while releasing access", validationFailure);
            }
            throw validationFailure;
        }
    }

    private void verify(final Snapshot before, final NDefMessage message) throws CardException
    {
        try
        {
            final Snapshot after = inspect(true);

            if (before.layout().firstSector() != after.layout().firstSector()
                    || !Arrays.equals(before.memory(), after.memory())
                    || !Arrays.equals(message.data(), ClassicTlv.read(after.memory()).data()))
            {
                throw failed("Classic read-back verification failed; inspect the card before writing again");
            }
        }
        catch (RuntimeException exception)
        {
            invalidated = true;
            throw new CardException("Invalid Classic mapping or message during read-back verification", exception);
        }
    }

    private Snapshot inspect(final boolean writing) throws CardException
    {
        load(DIRECTORY_KEY);
        authenticate(1);
        return inspectAuthenticatedDirectory(writing);
    }

    private Snapshot inspectAuthenticatedDirectory(final boolean writing) throws CardException
    {
        final byte[] directory = Arrays.copyOf(readBlock(1), 2 * BLOCK_BYTES);
        System.arraycopy(readBlock(2), 0, directory, BLOCK_BYTES, BLOCK_BYTES);
        final ClassicLayout layout = ClassicLayout.parse(directory, readBlock(3));
        final byte[] memory = new byte[layout.sectorCount() * DATA_BLOCKS_PER_SECTOR * BLOCK_BYTES];
        load(NFC_KEY);
        boolean firstWritable = false;
        for (int sectorIndex = 0; sectorIndex < layout.sectorCount(); sectorIndex++)
        {
            final int logicalStart = sectorIndex * DATA_BLOCKS_PER_SECTOR;
            final int physicalStart = layout.block(logicalStart);
            authenticate(physicalStart);
            final byte[] trailer = readBlock(physicalStart + BLOCKS_PER_SECTOR - 1);
            final boolean writable = layout.validateTrailer(trailer, writing);

            if (sectorIndex > 0 && writable != firstWritable)
            {
                throw new ReaderServiceException("Inconsistent NFC sector access across the directory allocation");
            }
            firstWritable = writable;
            for (int offset = 0; offset < DATA_BLOCKS_PER_SECTOR; offset++)
            {
                final int logical = logicalStart + offset;
                System.arraycopy(readBlock(layout.block(logical)), 0, memory, logical * BLOCK_BYTES, BLOCK_BYTES);
            }
        }
        return new Snapshot(layout, memory);
    }

    private void load(final byte[] publicKey) throws CardException
    {
        exchange(new CommandAPDU(ACS_CLASS, LOAD_KEY_INSTRUCTION, NO_DATA_BYTES, VOLATILE_SLOT, publicKey),
                NO_DATA_BYTES, "load public key");
    }

    private void authenticate(final int block) throws CardException
    {
        exchange(authenticationCommand(block), 0, "authenticate sector " + block / BLOCKS_PER_SECTOR);
    }

    private static CommandAPDU authenticationCommand(final int block)
    {
        final byte[] parameters = {1, 0, (byte) block, KEY_A, VOLATILE_SLOT};
        return new CommandAPDU(ACS_CLASS, AUTHENTICATE_INSTRUCTION, NO_DATA_BYTES, NO_DATA_BYTES, parameters);
    }

    private byte[] readBlock(final int block) throws CardException
    {
        return exchange(new CommandAPDU(ACS_CLASS, READ_BINARY_INSTRUCTION, NO_DATA_BYTES, block, BLOCK_BYTES),
                BLOCK_BYTES, "read block " + block);
    }

    private byte[] exchange(final CommandAPDU command, final int length, final String operation) throws CardException
    {
        final ResponseAPDU response = send(command, operation);
        requireSuccess(response, length, operation);
        return response.getData();
    }

    private ResponseAPDU send(final CommandAPDU command, final String operation) throws CardException
    {
        try
        {
            return channel.transmit(command);
        }
        catch (CardException | IllegalStateException exception)
        {
            invalidated = true;
            throw new CardException("Classic communication failed during " + operation, exception);
        }
    }

    private void requireSuccess(final ResponseAPDU response, final int length, final String operation) throws CardException
    {

        if (response.getSW() != SUCCESS_STATUS || response.getNr() != length)
        {
            throw failed("Classic %s failed (SW %04X, %d data bytes)".formatted(operation, response.getSW(), response.getNr()));
        }
    }

    private CardException failed(final String reason)
    {
        invalidated = true;
        return new CardException(reason);
    }

    private ExclusiveAccess acquire() throws CardException
    {

        if (invalidated)
        {
            throw new CardException("Reconnect and inspect the Classic card before another operation");
        }
        try
        {
            card.beginExclusive();
            return new ExclusiveAccess();
        }
        catch (CardException | IllegalStateException exception)
        {
            invalidated = true;
            throw new CardException("Could not acquire exclusive card access", exception);
        }
    }

    private final class ExclusiveAccess implements AutoCloseable
    {
        @Override
        public void close() throws CardException
        {
            try
            {
                card.endExclusive();
            }
            catch (CardException | IllegalStateException exception)
            {
                invalidated = true;
                throw new CardException("Could not release exclusive card access", exception);
            }
        }
    }

    private record Snapshot(ClassicLayout layout, byte[] memory)
    {
    }
}
