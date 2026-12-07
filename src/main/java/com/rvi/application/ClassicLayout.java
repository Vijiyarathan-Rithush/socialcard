package com.rvi.application;

import com.rvi.application.exception.ReaderServiceException;

/** MAD1 sectors belonging to a single contiguous NDEF allocation on a Classic 1K. */
final class ClassicLayout
{
    private static final int MAD_BYTES = 32;
    private static final int NFC_AID = 0xE103;
    private static final int DIRECTORY_AVAILABLE = 0x80;
    private static final int MULTI_APPLICATION = 0x40;
    private static final int DATA_BLOCKS_PER_SECTOR = 3;
    private static final int BLOCKS_PER_SECTOR = 4;

    // AN1304 Tables 4, 5, 7 and 8, in C1 C2 C3 order.
    private static final int DATA_READ_WRITE = 0b000;
    private static final int DATA_READ_ONLY = 0b010;
    private static final int MAD_DATA_ISSUER_WRITE = 0b100;
    private static final int TRAILER_ISSUER_WRITE = 0b011;
    private static final int TRAILER_READ_ONLY = 0b110;

    private final int firstSector;
    private final int sectorCount;

    private ClassicLayout(final int firstSector, final int sectorCount)
    {
        this.firstSector = firstSector;
        this.sectorCount = sectorCount;
    }

    static ClassicLayout parse(final byte[] mad32, final byte[] madTrailer)
    {
        final Access access = Access.decode(madTrailer);
        final int gpb = Byte.toUnsignedInt(madTrailer[9]);

        if ((gpb & ~MULTI_APPLICATION) != (DIRECTORY_AVAILABLE | 1))
        {
            throw new ReaderServiceException("Expected an available MAD1 directory with standard flags");
        }

        // The manufacturer block's condition is only a recommendation (AN1304 Table 4 note i).

        if (!access.matches(1, MAD_DATA_ISSUER_WRITE, TRAILER_ISSUER_WRITE)
            && !access.matches(1, DATA_READ_ONLY, TRAILER_READ_ONLY))
        {
            throw new ReaderServiceException("Unsupported MAD1 sector access conditions");
        }

        if (mad32 == null || mad32.length != MAD_BYTES)
        {
            throw new ReaderServiceException("Expected both 16-byte MAD1 directory blocks");
        }

        if (Byte.toUnsignedInt(mad32[0]) != crc(mad32, 1))
        {
            throw new ReaderServiceException("MAD1 directory CRC mismatch");
        }

        if (Byte.toUnsignedInt(mad32[1]) > 15)
        {
            throw new ReaderServiceException("Unsupported MAD1 publisher pointer or reserved info bits");
        }

        int first = 0;
        int count = 0;

        for (int sector = 1; sector <= 15; sector++)
        {
            final int offset = sector * 2;
            final int aid = Byte.toUnsignedInt(mad32[offset]) | (Byte.toUnsignedInt(mad32[offset + 1]) << 8);

            if (aid == NFC_AID)
            {

                if (count == 0)
                {
                    first = sector;
                }
                else if (sector != first + count)
                {
                    throw new ReaderServiceException("MAD1 NFC sectors are not contiguous");
                }

                count++;
            }
            else if ((gpb & MULTI_APPLICATION) == 0 && (aid >>> 8) != 0)
            {
                throw new ReaderServiceException("Mono-application MAD1 contains a different application");
            }
        }

        if (count == 0)
        {
            throw new ReaderServiceException("MAD1 does not allocate sectors to NDEF");
        }

        return new ClassicLayout(first, count);
    }

    // AN10787 §3.7 quotes a coprocessor preset of E3. C7 (E3 with reversed bit order)
    // is the MSB-first direct seed that reproduces both halves of Table 11 in memory order.
    static int crc(final byte[] data, final int start)
    {
        int register = 0xC7;

        for (int index = start; index < data.length; index++)
        {
            register ^= Byte.toUnsignedInt(data[index]);

            for (int bit = 0; bit < Byte.SIZE; bit++)
            {
                final int feedback;

                if ((register & 0x80) == 0)
                {
                    feedback = 0;
                }
                else
                {
                    feedback = 0x1D;
                }
                register = ((register << 1) ^ feedback) & 0xFF;
            }
        }

        return register;
    }

    int firstSector()
    {
        return firstSector;
    }

    int sectorCount()
    {
        return sectorCount;
    }

    int block(final int logicalBlockIndex)
    {

        if (logicalBlockIndex < 0 || logicalBlockIndex >= sectorCount * DATA_BLOCKS_PER_SECTOR)
        {
            throw new IndexOutOfBoundsException("Block is outside the MAD1 NFC allocation");
        }

        final int sector = firstSector + logicalBlockIndex / DATA_BLOCKS_PER_SECTOR;
        return sector * BLOCKS_PER_SECTOR + logicalBlockIndex % DATA_BLOCKS_PER_SECTOR;
    }

    /** Checks the simple mapping profile and returns whether the NFC sector is writable with public key A. */
    boolean validateTrailer(final byte[] trailer, final boolean writing)
    {
        final Access access = Access.decode(trailer);
        final int gpb = Byte.toUnsignedInt(trailer[9]);

        if ((gpb >>> 6) != 1)
        {
            throw new ReaderServiceException("Unsupported NFC mapping major version");
        }

        // All minor versions of the same major remain accessible (AN1304 Table 12).
        final int rights = gpb & 0x0F;

        if (rights == 0 && access.matches(0, DATA_READ_WRITE, TRAILER_ISSUER_WRITE))
        {
            return true;
        }

        if (rights == 3 && access.matches(0, DATA_READ_ONLY, TRAILER_READ_ONLY))
        {

            if (writing)
            {
                throw new ReaderServiceException("The NFC sector is read-only");
            }

            return false;
        }

        throw new ReaderServiceException("Unsupported or inconsistent NFC sector permissions");
    }

    private record Access(int c1, int c2, int c3)
    {
        static Access decode(final byte[] trailer)
        {

            if (trailer == null || trailer.length != 16)
            {
                throw new ReaderServiceException("Expected a 16-byte Classic sector trailer");
            }

            final int b6 = Byte.toUnsignedInt(trailer[6]);
            final int b7 = Byte.toUnsignedInt(trailer[7]);
            final int b8 = Byte.toUnsignedInt(trailer[8]);
            final int c1 = b7 >>> 4;
            final int c2 = b8 & 0x0F;
            final int c3 = b8 >>> 4;

            if ((c1 ^ (b6 & 0x0F)) != 0x0F || (c2 ^ (b6 >>> 4)) != 0x0F || (c3 ^ (b7 & 0x0F)) != 0x0F)
            {
                throw new ReaderServiceException("Invalid redundancy in Classic sector access bits");
            }

            return new Access(c1, c2, c3);
        }

        boolean matches(final int firstDataBlock, final int dataCondition, final int trailerCondition)
        {
            for (int block = firstDataBlock; block < DATA_BLOCKS_PER_SECTOR; block++)
            {

                if (condition(block) != dataCondition)
                {
                    return false;
                }
            }

            return condition(DATA_BLOCKS_PER_SECTOR) == trailerCondition;
        }

        private int condition(final int block)
        {
            return (((c1 >>> block) & 1) << 2) | (((c2 >>> block) & 1) << 1) | ((c3 >>> block) & 1);
        }
    }
}
