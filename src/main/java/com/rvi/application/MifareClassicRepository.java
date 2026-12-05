package com.rvi.application;

import com.rvi.application.exception.ReaderServiceException;
import com.rvi.domain.NDefMessage;

import javax.smartcardio.Card;
import javax.smartcardio.CardChannel;
import javax.smartcardio.CardException;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;
import java.util.Arrays;
import java.util.HexFormat;

/** NXP AN1304 mapping for preformatted Classic 1K cards, over ACR122U storage commands. */
final class MifareClassicRepository implements IReaderRepository
{
    private static final int BLOCK_BYTES = 16;
    private static final int BLOCKS_PER_SECTOR = 4;
    private static final int DATA_BLOCKS_PER_SECTOR = 3;
    private static final int ACS_CLASS = 0xFF;
    private static final int VOLATILE_SLOT = 0;
    private static final byte KEY_A = 0x60;
    private static final byte[] DIRECTORY_KEY = HexFormat.of().parseHex("a0a1a2a3a4a5");
    private static final byte[] NFC_KEY = HexFormat.of().parseHex("d3f7d3f7d3f7");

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
            final Snapshot before = inspect(true);
            ClassicTlv.write(before.memory(), message, (logical, data) ->
            {
                final int physical = before.layout().block(logical);
                authenticate(physical);
                exchange(new CommandAPDU(ACS_CLASS, 0xD6, 0, physical, data), 0, "update block " + physical);
            });
            verify(before, message);
            return null;
        });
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
        exchange(new CommandAPDU(ACS_CLASS, 0x82, 0, VOLATILE_SLOT, publicKey), 0, "load public key");
    }

    private void authenticate(final int block) throws CardException
    {
        final byte[] parameters = {1, 0, (byte) block, KEY_A, VOLATILE_SLOT};
        exchange(new CommandAPDU(ACS_CLASS, 0x86, 0, 0, parameters), 0, "authenticate sector " + block / BLOCKS_PER_SECTOR);
    }

    private byte[] readBlock(final int block) throws CardException
    {
        return exchange(new CommandAPDU(ACS_CLASS, 0xB0, 0, block, BLOCK_BYTES), BLOCK_BYTES, "read block " + block);
    }

    private byte[] exchange(final CommandAPDU command, final int length, final String operation) throws CardException
    {
        final ResponseAPDU response;
        try
        {
            response = channel.transmit(command);
        }
        catch (CardException | IllegalStateException exception)
        {
            invalidated = true;
            throw new CardException("Classic communication failed during " + operation, exception);
        }
        if (response.getSW() != 0x9000 || response.getNr() != length)
        {
            throw failed("Classic %s failed (SW %04X, %d data bytes)".formatted(operation, response.getSW(), response.getNr()));
        }
        return response.getData();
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
