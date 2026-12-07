package com.rvi.application;

import com.rvi.application.exception.ReaderServiceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

final class ClassicLayoutTest
{
    private static final HexFormat HEX = HexFormat.of();

    @Test
    void reproducesBothBlocksOfNxpTable11AndTheIndependentCheckString()
    {
        // AN10787 Table 11 prints bytes 15..0 in each row. These are in physical read order.
        final byte[] mad = HEX.parseHex("89010108010801080000000000000400" + "03100310021002100000000000001130");
        assertEquals(0x89, ClassicLayout.crc(mad, 1));
        assertEquals(0x99, ClassicLayout.crc("123456789".getBytes(StandardCharsets.US_ASCII), 0));
    }

    @Test
    void mapsEveryContiguousAllocationSkippingAllTrailers()
    {
        for (int first = 1; first <= 15; first++)
        {
            for (int last = first; last <= 15; last++)
            {
                final byte[] directory = directory(first, last);
                final ClassicLayout layout = ClassicLayout.parse(directory, trailer("787788C1"));
                directory[first * 2] = 0; // Layout retains no reference to mutable MAD bytes.
                assertEquals(first, layout.firstSector());
                assertEquals(last - first + 1, layout.sectorCount());
                int logical = 0;

                for (int physical = first * 4; physical < (last + 1) * 4; physical++)
                {
                    if (physical % 4 != 3)
                    {
                        assertEquals(physical, layout.block(logical++));
                    }
                }

                assertThrows(IndexOutOfBoundsException.class, () -> layout.block(-1));
                assertThrows(IndexOutOfBoundsException.class, () -> layout.block(layout.sectorCount() * 3));
            }
        }
    }

    @Test
    void acceptsMonoAndMultiDirectoryProfilesAndIgnoresManufacturerBlockCondition()
    {
        final byte[] directory = directory(4, 5);
        directory[1] = 4;
        directory[2] = 2; // Reserved sector outside the allocation.
        reseal(directory);
        for (final int gpb : new int[] {0x81, 0xC1})
        {
            for (int manufacturer = 0; manufacturer < 8; manufacturer++)
            {
                assertEquals(4, ClassicLayout.parse(directory, conditions(gpb, manufacturer, 4, 4, 3)).firstSector());
                assertEquals(2, ClassicLayout.parse(directory, conditions(gpb, manufacturer, 2, 2, 6)).sectorCount());
            }
        }

        directory[3] = 0x55; // A distinct application is only supported on a multi-application card.
        reseal(directory);
        assertThrows(ReaderServiceException.class, () -> ClassicLayout.parse(directory, trailer("78778881")));
        assertEquals(4, ClassicLayout.parse(directory, trailer("787788C1")).firstSector());
    }

    @Test
    void rejectsMalformedDirectoryOrUnreachableAllocation()
    {
        final byte[] trailer = trailer("787788C1");
        final byte[] directory = directory(5, 7);
        assertThrows(ReaderServiceException.class, () -> ClassicLayout.parse(null, trailer));
        assertThrows(ReaderServiceException.class, () -> ClassicLayout.parse(new byte[31], trailer));
        assertThrows(ReaderServiceException.class, () -> ClassicLayout.parse(directory, new byte[15]));

        directory[1] = 1;
        assertThrows(ReaderServiceException.class, () -> ClassicLayout.parse(directory, trailer)); // Stale CRC.
        directory[1] = 16;
        reseal(directory);
        assertThrows(ReaderServiceException.class, () -> ClassicLayout.parse(directory, trailer));
        directory[1] = 0;
        directory[12] = 0;
        reseal(directory);
        assertThrows(ReaderServiceException.class, () -> ClassicLayout.parse(directory, trailer)); // Hole at sector 6.

        final byte[] reversed = new byte[32];
        reversed[2] = (byte) 0xE1;
        reversed[3] = 0x03;
        reseal(reversed);
        assertThrows(ReaderServiceException.class, () -> ClassicLayout.parse(reversed, trailer));
    }

    @ParameterizedTest
    @ValueSource(ints = {0x01, 0x41, 0xC0, 0xC2, 0xC3, 0xC5, 0xE1})
    void rejectsUnavailableDirectoryUnsupportedVersionAndReservedFlags(final int gpb)
    {
        final byte[] trailer = trailer("787788C1");
        trailer[9] = (byte) gpb;
        assertThrows(ReaderServiceException.class, () -> ClassicLayout.parse(directory(1, 15), trailer));
    }

    @Test
    void rejectsEverySingleBitCorruptionInEitherAccessCopy()
    {
        final byte[] directory = directory(1, 15);
        final ClassicLayout layout = ClassicLayout.parse(directory, trailer("787788C1"));

        for (int bit = 0; bit < 24; bit++)
        {
            final byte[] mad = trailer("787788C1");
            final byte[] nfc = trailer("7F078840");
            final int offset = 6 + bit / 8;
            mad[offset] ^= (byte) (1 << (bit % 8));
            nfc[offset] ^= (byte) (1 << (bit % 8));
            assertThrows(ReaderServiceException.class, () -> ClassicLayout.parse(directory, mad));
            assertThrows(ReaderServiceException.class, () -> layout.validateTrailer(nfc, false));
        }
    }

    @Test
    void testsAllGpbVersionsAndAccessCombinations()
    {
        final ClassicLayout layout = ClassicLayout.parse(directory(1, 15), trailer("787788C1"));
        for (int gpb = 0; gpb < 256; gpb++)
        {
            final byte[] rw = trailer("7F078840");
            final byte[] ro = trailer("078F0F43");
            rw[9] = (byte) gpb;
            ro[9] = (byte) gpb;
            if ((gpb & 0xCF) == 0x40)
            {
                assertTrue(layout.validateTrailer(rw, false));
                assertTrue(layout.validateTrailer(rw, true));
                assertThrows(ReaderServiceException.class, () -> layout.validateTrailer(ro, false));
            }
            else if ((gpb & 0xCF) == 0x43)
            {
                assertFalse(layout.validateTrailer(ro, false));
                assertThrows(ReaderServiceException.class, () -> layout.validateTrailer(ro, true));
                assertThrows(ReaderServiceException.class, () -> layout.validateTrailer(rw, false));
            }
            else
            {
                assertThrows(ReaderServiceException.class, () -> layout.validateTrailer(rw, false));
                assertThrows(ReaderServiceException.class, () -> layout.validateTrailer(ro, false));
            }
        }
    }

    @Test
    void checksEveryDataAndTrailerConditionInItsOwnGroupAgainstTheStandardProfiles()
    {
        final ClassicLayout layout = ClassicLayout.parse(directory(1, 2), trailer("787788C1"));

        for (final boolean writable : new boolean[] {true, false})
        {
            final int dataCondition;
            if (writable)
            {
                dataCondition = 0;
            }
            else
            {
                dataCondition = 2;
            }
            final int trailerCondition;
            if (writable)
            {
                trailerCondition = 3;
            }
            else
            {
                trailerCondition = 6;
            }
            for (int group = 0; group <= 3; group++)
            {
                for (int code = 0; code < 8; code++)
                {
                    final int[] groups = {dataCondition, dataCondition, dataCondition, trailerCondition};
                    final boolean matches = code == groups[group];
                    groups[group] = code;
                    final byte[] trailer;
                    if (writable)
                    {
                        trailer = conditions(0x40, groups);
                    }
                    else
                    {
                        trailer = conditions(0x43, groups);
                    }
                    if (matches)
                    {
                        assertEquals(writable, layout.validateTrailer(trailer, false));
                    }
                    else
                    {
                        assertThrows(ReaderServiceException.class, () -> layout.validateTrailer(trailer, false));
                    }
                }
            }
        }
    }

    @Test
    void checksBothDirectoryBlocksAndTheDirectoryTrailer()
    {
        final byte[] directory = directory(1, 2);
        for (final boolean issuerWrite : new boolean[] {true, false})
        {
            final int dataCondition;
            if (issuerWrite)
            {
                dataCondition = 4;
            }
            else
            {
                dataCondition = 2;
            }
            final int trailerCondition;
            if (issuerWrite)
            {
                trailerCondition = 3;
            }
            else
            {
                trailerCondition = 6;
            }
            for (int group = 1; group <= 3; group++)
            {
                for (int code = 0; code < 8; code++)
                {
                    final int[] groups = {0, dataCondition, dataCondition, trailerCondition};
                    final boolean matches = code == groups[group];
                    groups[group] = code;
                    final byte[] trailer = conditions(0xC1, groups);
                    if (matches)
                    {
                        assertEquals(2, ClassicLayout.parse(directory, trailer).sectorCount());
                    }
                    else
                    {
                        assertThrows(ReaderServiceException.class, () -> ClassicLayout.parse(directory, trailer));
                    }
                }
            }
        }
    }

    private static byte[] conditions(final int gpb, final int... codes)
    {
        final byte[] trailer = new byte[16];
        trailer[9] = (byte) gpb;

        for (int group = 0; group < codes.length; group++)
        {
            final int c1 = (codes[group] >>> 2) & 1;
            final int c2 = (codes[group] >>> 1) & 1;
            final int c3 = codes[group] & 1;
            trailer[6] |= (byte) ((((c2 ^ 1) << 4) | (c1 ^ 1)) << group);
            trailer[7] |= (byte) (((c1 << 4) | (c3 ^ 1)) << group);
            trailer[8] |= (byte) (((c3 << 4) | c2) << group);
        }

        return trailer;
    }

    private static byte[] trailer(final String accessAndGpb)
    {
        final byte[] trailer = new byte[16];
        System.arraycopy(HEX.parseHex(accessAndGpb), 0, trailer, 6, 4);
        return trailer;
    }

    private static byte[] directory(final int first, final int last)
    {
        final byte[] directory = new byte[32];

        for (int sector = first; sector <= last; sector++)
        {
            directory[sector * 2] = 0x03;
            directory[sector * 2 + 1] = (byte) 0xE1;
        }

        reseal(directory);
        return directory;
    }

    private static void reseal(final byte[] directory)
    {
        directory[0] = (byte) ClassicLayout.crc(directory, 1);
    }
}
