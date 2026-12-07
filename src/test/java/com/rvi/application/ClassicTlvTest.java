package com.rvi.application;

import com.rvi.application.exception.CardCapacityException;
import com.rvi.application.exception.TlvException;
import com.rvi.domain.NDefMessage;
import com.rvi.domain.exception.NDefMessageException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import javax.smartcardio.CardException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class ClassicTlvTest
{
    private static final int CAPACITY = 720;

    private static NDefMessage message(final int size)
    {
        // URI RTD with an https:// prefix. Short records have five overhead bytes, long ones eight.
        final boolean shortRecord = size <= 259;
        final int overhead;
        if (shortRecord)
        {
            overhead = 5;
        }
        else
        {
            overhead = 8;
        }
        final byte[] data = new byte[size];
        if (shortRecord)
        {
            data[0] = (byte) 0xD1;
        }
        else
        {
            data[0] = (byte) 0xC1;
        }
        data[1] = 1;
        final int payloadSize = size - overhead + 1;
        if (shortRecord)
        {
            data[2] = (byte) payloadSize;
        }
        else
        {
            data[4] = (byte) (payloadSize >>> 8);
            data[5] = (byte) payloadSize;
        }
        data[overhead - 2] = 0x55;
        data[overhead - 1] = 4;
        Arrays.fill(data, overhead, size, (byte) 'x');
        return new NDefMessage(data);
    }

    private static byte[] initial(final int offset, final NDefMessage previous)
    {
        final byte[] memory = new byte[CAPACITY];
        final byte[] tlv;
        if (previous == null)
        {
            tlv = new byte[] {3, 0, (byte) 0xFE};
        }
        else
        {
            tlv = new TlvEncoder().encode(previous);
        }
        System.arraycopy(tlv, 0, memory, offset, tlv.length);
        return memory;
    }

    private static List<byte[]> writeAndTrace(final byte[] snapshot, final NDefMessage replacement) throws CardException
    {
        final byte[] device = snapshot.clone();
        final List<byte[]> states = new ArrayList<>();
        ClassicTlv.write(snapshot, replacement, (index, block) ->
        {
            assertEquals(16, block.length);
            System.arraycopy(block, 0, device, index * 16, 16);
            states.add(device.clone());
        });
        assertArrayEquals(device, snapshot);
        return states;
    }

    @ParameterizedTest
    @CsvSource({"0,8,254", "14,254,255", "13,255,254", "46,255,300", "15,300,8", "47,8,300"})
    void updatesMessagesAcrossHeaderBlockAndSectorBoundaries(final int start, final int previous, final int next)
            throws CardException
    {
        final byte[] memory = initial(start, message(previous));
        final byte[] initial = memory.clone();
        final NDefMessage expected = message(next);
        final List<byte[]> states = writeAndTrace(memory, expected);
        final int lengthOffset = start + 1;
        assertEquals(0, states.getFirst()[lengthOffset]);
        for (final byte[] state : states)
        {
            assertArrayEquals(Arrays.copyOf(initial, start), Arrays.copyOf(state, start));
            if (state[lengthOffset] != 0)
            {
                final int headerSize;
                if (next >= 255)
                {
                    headerSize = 4;
                }
                else
                {
                    headerSize = 2;
                }
                final int body = start + headerSize;
                assertArrayEquals(expected.data(), Arrays.copyOfRange(state, body, body + next));
                assertEquals(next, visibleLength(state, start));
            }
        }
        final byte[] encoded = new TlvEncoder().encode(expected);
        assertArrayEquals(encoded, Arrays.copyOfRange(memory, start, start + encoded.length));
        assertArrayEquals(Arrays.copyOfRange(initial, start + encoded.length, CAPACITY),
                Arrays.copyOfRange(memory, start + encoded.length, CAPACITY));
        assertEquals(expected, ClassicTlv.read(memory));
    }

    private static int visibleLength(final byte[] state, final int start)
    {
        final int first = Byte.toUnsignedInt(state[start + 1]);
        if (first == 255)
        {
            return Byte.toUnsignedInt(state[start + 2]) * 256 + Byte.toUnsignedInt(state[start + 3]);
        }
        else
        {
            return first;
        }
    }

    @ParameterizedTest
    @CsvSource({"0,715,true", "0,716,false", "13,703,false"})
    void usesLastMappedByteWithOrWithoutTerminator(final int start, final int size, final boolean terminated)
            throws CardException
    {
        final byte[] memory = initial(start, null);
        final NDefMessage expected = message(size);
        writeAndTrace(memory, expected);

        assertEquals(expected, ClassicTlv.read(memory));
        if (terminated)
        {
            assertEquals((byte) 0xFE, memory[CAPACITY - 1]);
        }
        else
        {
            assertEquals((byte) 'x', memory[CAPACITY - 1]);
        }
    }

    @Test
    void rejectsOversizeBeforeAnyBlockUpdate()
    {
        final byte[] memory = initial(14, null);
        assertThrows(CardCapacityException.class,
                () -> ClassicTlv.write(memory, message(703), (i, b) -> fail("Unexpected write")));
    }

    @Test
    void preservesProprietaryAndReservedPrefixIncludingEmbeddedTypeBytes() throws CardException
    {
        final byte[] prefix = HexFormat.of().parseHex("FD0303FEFF00020203FD");
        final byte[] memory = initial(prefix.length, null);
        System.arraycopy(prefix, 0, memory, 0, prefix.length);
        final NDefMessage next = message(100);
        writeAndTrace(memory, next);
        assertArrayEquals(prefix, Arrays.copyOf(memory, prefix.length));
        assertEquals(next, ClassicTlv.read(memory));
    }

    @Test
    void skipsExtendedProprietaryValueAndIgnoresPaddingWithoutTerminator()
    {
        final byte[] memory = initial(259, message(10));
        memory[0] = (byte) 0xFD;
        memory[1] = (byte) 0xFF;
        memory[3] = (byte) 0xFF;
        Arrays.fill(memory, 4, 259, (byte) 0xFE);
        memory[259 + 12] = 0;
        assertEquals(message(10), ClassicTlv.read(memory));
    }

    @ParameterizedTest
    @ValueSource(strings = {"FD0303FEFF", "0202FD03", "0301FF"})
    void readsFirstAndRefusesToHideLaterTlvs(final String following)
    {
        final NDefMessage first = message(8);
        final byte[] memory = initial(0, first);
        final byte[] suffix = HexFormat.of().parseHex(following + "FE");
        System.arraycopy(suffix, 0, memory, 2 + 8, suffix.length);
        assertEquals(first, ClassicTlv.read(memory));
        assertThrows(TlvException.class, () -> ClassicTlv.write(memory, message(10), (i, b) -> fail("Unexpected write")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"03", "03FF", "03FF00", "03FF00FE", "03FFFFFF", "03FF0100", "FE0300", "FDF0", "FD00"})
    void rejectsMalformedOrMissingTlvBeforeModification(final String hex)
    {
        final byte[] memory = new byte[16];
        final byte[] fragment = HexFormat.of().parseHex(hex);
        System.arraycopy(fragment, 0, memory, memory.length - fragment.length, fragment.length);
        assertThrows(TlvException.class, () -> ClassicTlv.read(memory));
        assertThrows(TlvException.class, () -> ClassicTlv.write(memory, message(8), (i, b) -> fail("Unexpected write")));
    }

    @Test
    void distinguishesEmptyFromInvalidNdef()
    {
        final byte[] memory = initial(0, null);
        assertThrows(TlvException.class, () -> ClassicTlv.read(memory));
        memory[1] = 1;
        memory[2] = 0;
        memory[3] = (byte) 0xFE;
        assertThrows(NDefMessageException.class, () -> ClassicTlv.read(memory));
        assertThrows(NDefMessageException.class,
                () -> ClassicTlv.write(memory, message(8), (i, b) -> fail("Unexpected write")));
    }

    @Test
    void stopsAtEveryFailedBlockIncludingFinalLengthAndTerminator() throws CardException
    {
        final int start = 14;
        final byte[] before = initial(start, message(8));
        final NDefMessage next = message(300);
        final List<byte[]> acknowledged = writeAndTrace(before.clone(), next);
        final int terminator = start + 4 + next.data().length;
        assertEquals(0, acknowledged.get(acknowledged.size() - 2)[terminator]);
        assertEquals((byte) 0xFE, acknowledged.getLast()[terminator]);

        for (int failureIndex = 0; failureIndex < acknowledged.size(); failureIndex++)
        {
            final int failAt = failureIndex;
            final int[] calls = {0};
            final byte[] snapshot = before.clone();
            final CardException failure = new CardException("Lost response");
            assertSame(failure, assertThrows(CardException.class, () ->
                    ClassicTlv.write(snapshot, next, (index, block) ->
                    {
                        if (calls[0]++ == failAt)
                        {
                            throw failure;
                        }
                    })));
            assertEquals(failAt + 1, calls[0]);
            if (failAt == 0)
            {
                assertArrayEquals(before, snapshot);
            }
            else
            {
                assertArrayEquals(acknowledged.get(failAt - 1), snapshot);
            }
        }
    }
}
