package com.rvi.application;

import com.rvi.application.exception.CardCapacityException;
import com.rvi.application.exception.TlvException;
import com.rvi.domain.NDefMessage;

import javax.smartcardio.CardException;
import java.util.Arrays;

/** AN1304 rev. 1.3, sections 2.6 and 6.4. Logical memory contains only mapped data blocks. */
final class ClassicTlv
{
    private static final int BLOCK_BYTES = 16;
    private static final int NULL = 0x00;
    private static final int NDEF = 0x03;
    private static final int TERMINATOR = 0xFE;
    private static final int EXTENDED = 0xFF;

    private ClassicTlv()
    {
    }

    @FunctionalInterface
    interface BlockWriter
    {
        void write(int logicalBlock, byte[] block) throws CardException;
    }

    static NDefMessage read(final byte[] memory)
    {
        final Slot slot = locate(memory);

        if (slot.length() == 0)
        {
            throw new TlvException("Classic tag contains an empty NDEF TLV");
        }
        return slot.message(memory);
    }

    /** Advances the snapshot only after an acknowledged full-block update. The caller verifies it by reading anew. */
    static void write(final byte[] memory, final NDefMessage message, final BlockWriter writer) throws CardException
    {
        final Slot slot = locate(memory);

        if (slot.hasFollowingData())
        {
            throw new TlvException("Writing would hide or overwrite a TLV following the first NDEF TLV");
        }

        if (slot.length() > 0)
        {
            slot.message(memory);
        }

        final byte[] encoded = new TlvEncoder().encode(message);
        final int tlvSize = encoded.length - 1; // Encoder includes a terminator; an exact fit omits it.
        final int available = memory.length - slot.start();

        if (tlvSize > available)
        {
            throw new CardCapacityException(tlvSize, available);
        }

        final int lengthOffset = slot.start() + 1;
        final int headerSize;

        if (Byte.toUnsignedInt(encoded[1]) == EXTENDED)
        {
            headerSize = 4;
        }
        else
        {
            headerSize = 2;
        }
        update(memory, lengthOffset, new byte[] {0}, writer);
        update(memory, slot.start() + headerSize, Arrays.copyOfRange(encoded, headerSize, tlvSize), writer);

        // A three-byte length can straddle blocks. Publish the FF marker only after its two bytes are ready.

        if (headerSize == 4)
        {
            update(memory, lengthOffset + 1, Arrays.copyOfRange(encoded, 2, 4), writer);
        }
        update(memory, lengthOffset, new byte[] {encoded[1]}, writer);

        if (tlvSize < available)
        {
            update(memory, slot.start() + tlvSize, new byte[] {(byte) TERMINATOR}, writer);
        }
    }

    private static Slot locate(final byte[] memory)
    {

        if (memory == null || memory.length == 0 || memory.length % BLOCK_BYTES != 0)
        {
            throw new TlvException("Expected complete Classic data blocks");
        }
        Slot first = null;
        boolean hasFollowingData = false;
        int offset = 0;
        while (offset < memory.length)
        {
            final int start = offset;
            final int type = Byte.toUnsignedInt(memory[offset++]);

            if (type == TERMINATOR)
            {
                break;
            }

            if (type == NULL)
            {
                continue;
            }

            // Proprietary and reserved types have the same length field as NDEF (section 2.6).

            if (offset >= memory.length)
            {
                throw new TlvException("Missing Classic TLV length");
            }
            int length = Byte.toUnsignedInt(memory[offset++]);

            if (length == EXTENDED)
            {

                if (memory.length - offset < 2)
                {
                    throw new TlvException("Incomplete extended Classic TLV length");
                }
                length = Byte.toUnsignedInt(memory[offset]) << 8 | Byte.toUnsignedInt(memory[offset + 1]);
                offset += 2;

                if (length < EXTENDED || length == 0xFFFF)
                {
                    throw new TlvException("Invalid extended Classic TLV length");
                }
            }

            if (length > memory.length - offset)
            {
                throw new TlvException("Classic TLV length exceeds mapped memory");
            }

            if (first != null)
            {
                hasFollowingData = true;
            }
            else if (type == NDEF)
            {
                first = new Slot(start, offset, length, false);
            }
            offset += length;
        }

        if (first == null)
        {
            throw new TlvException("No NDEF TLV in mapped Classic memory");
        }
        return new Slot(first.start(), first.valueOffset(), first.length(), hasFollowingData);
    }

    private record Slot(int start, int valueOffset, int length, boolean hasFollowingData)
    {
        NDefMessage message(final byte[] memory)
        {
            return new NDefMessage(Arrays.copyOfRange(memory, valueOffset, valueOffset + length));
        }
    }

    private static void update(final byte[] memory, final int offset, final byte[] values, final BlockWriter writer)
            throws CardException
    {
        int copied = 0;
        while (copied < values.length)
        {
            final int address = offset + copied;
            final int withinBlock = address % BLOCK_BYTES;
            final int count = Math.min(BLOCK_BYTES - withinBlock, values.length - copied);

            if (!Arrays.equals(memory, address, address + count, values, copied, copied + count))
            {
                final int blockStart = address - withinBlock;
                final byte[] block = Arrays.copyOfRange(memory, blockStart, blockStart + BLOCK_BYTES);
                System.arraycopy(values, copied, block, withinBlock, count);
                writer.write(blockStart / BLOCK_BYTES, block);
                System.arraycopy(values, copied, memory, address, count);
            }
            copied += count;
        }
    }
}
