package com.rvi.service;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.function.BiFunction;
import javax.smartcardio.ATR;
import javax.smartcardio.Card;
import javax.smartcardio.CardChannel;
import javax.smartcardio.CardException;
import javax.smartcardio.CardTerminal;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;

import static org.junit.jupiter.api.Assertions.*;

/** ACR122U storage commands on one Classic 1K fixture, with no production protocol helpers. */
final class ClassicTestTerminal extends CardTerminal
{
    static final int FIRST_SECTOR = 4;
    static final int LAST_SECTOR = 10;
    static final HexFormat HEX = HexFormat.of();
    enum Fault { NONE, STATUS, REJECT_AUTH, LENGTH, REMOVE, LOSE_ACK, FLIP_READ_BYTE }

    final byte[][] blocks = new byte[64][16];
    final List<CommandAPDU> commands = new ArrayList<>();
    final List<Boolean> disconnects = new ArrayList<>();
    BiFunction<Integer, CommandAPDU, Fault> inject = (index, command) -> Fault.NONE;
    boolean present = true;
    boolean failDisconnect;
    boolean failEndExclusive;
    int connections;
    int beginCount;
    int endCount;

    ClassicTestTerminal()
    {
        for (int block = 0; block < blocks.length; block++)
        {
            Arrays.fill(blocks[block], (byte) (0x80 + block));
        }

        // Stored CRC, publisher sector 1, foreign AID 5501, contiguous NFC sectors 4..10.
        blocks[1] = HEX.parseHex("0b0101550000000003e103e103e103e1");
        blocks[2] = HEX.parseHex("03e103e103e100000000000000000000");
        setPermissions(0, "787788C1");

        for (int sector = FIRST_SECTOR; sector <= LAST_SECTOR; sector++)
        {
            setPermissions(sector, "7F078840");
            for (int block = 0; block < 3; block++)
            {
                Arrays.fill(blocks[sector * 4 + block], (byte) 0);
            }
        }

        // Independent, known-length URI record for https://a, starting with one NULL TLV.
        final byte[] fixture = HEX.parseHex("000306d10102550461fe");
        System.arraycopy(fixture, 0, blocks[FIRST_SECTOR * 4], 0, fixture.length);
    }

    private boolean factoryFixture;

    static ClassicTestTerminal factoryBlank()
    {
        final ClassicTestTerminal terminal = new ClassicTestTerminal();
        terminal.factoryFixture = true;
        for (int block = 1; block < terminal.blocks.length; block++)
        {
            if (block % 4 == 3)
            {
                terminal.blocks[block] = HEX.parseHex("ffffffffffffff078069ffffffffffff");
            }
            else
            {
                terminal.blocks[block] = new byte[16];
            }
        }
        return terminal;
    }

    void setPermissions(final int sector, final String accessAndGpb)
    {
        final byte[] trailer = blocks[sector * 4 + 3];
        Arrays.fill(trailer, (byte) 0); // Key A and secret Key B are masked on read.
        System.arraycopy(HEX.parseHex(accessAndGpb), 0, trailer, 6, 4);
    }

    long attemptedWrites()
    {
        return commands.stream().filter(command -> command.getINS() == 0xD6).count();
    }

    byte[][] snapshot()
    {
        return Arrays.stream(blocks).map(byte[]::clone).toArray(byte[][]::new);
    }

    void assertProtectedBlocks(final byte[][] before)
    {
        for (int block = 0; block < blocks.length; block++)
        {
            if (!dataBlock(block))
            {
                assertArrayEquals(before[block], blocks[block], "Protected physical block " + block);
            }
        }
    }

    private static boolean dataBlock(final int block)
    {
        return block / 4 >= FIRST_SECTOR && block / 4 <= LAST_SECTOR && block % 4 < 3;
    }

    @Override
    public String getName()
    {
        return "Test ACR122U " + System.identityHashCode(this);
    }

    @Override
    public Card connect(final String protocol)
    {
        assertEquals("*", protocol);
        assertTrue(present);
        connections++;
        return new Connection();
    }

    @Override
    public boolean isCardPresent()
    {
        return present;
    }

    @Override
    public boolean waitForCardPresent(final long timeout)
    {
        throw new AssertionError("Unexpected wait");
    }

    @Override
    public boolean waitForCardAbsent(final long timeout)
    {
        throw new AssertionError("Unexpected wait");
    }

    private final class Connection extends Card
    {
        private final Channel channel = new Channel(this);
        private boolean exclusive;
        private boolean closed;

        @Override
        public ATR getATR()
        {
            return new ATR(HEX.parseHex("3b8f8001804f0ca000000306030001000000006a"));
        }

        @Override
        public String getProtocol()
        {
            return "T=1";
        }

        @Override
        public CardChannel getBasicChannel()
        {
            return channel;
        }

        @Override
        public void beginExclusive()
        {
            assertFalse(closed);
            assertFalse(exclusive);
            exclusive = true;
            beginCount++;
        }

        @Override
        public void endExclusive() throws CardException
        {
            assertTrue(exclusive);
            exclusive = false;
            endCount++;
            if (failEndExclusive)
            {
                throw new CardException("Reader lost during endExclusive");
            }
        }

        @Override
        public void disconnect(final boolean reset) throws CardException
        {
            assertFalse(exclusive);
            assertFalse(closed);
            closed = true;
            disconnects.add(reset);
            if (failDisconnect)
            {
                throw new CardException("Reader removed during disconnect");
            }
        }

        @Override
        public CardChannel openLogicalChannel()
        {
            throw new AssertionError("Only the basic channel is available");
        }

        @Override
        public byte[] transmitControlCommand(final int controlCode, final byte[] command)
        {
            throw new AssertionError("Unexpected control command");
        }
    }

    private final class Channel extends CardChannel
    {
        private final Connection connection;
        private byte[] slotZero;
        private int authenticatedSector = -1;

        Channel(final Connection connection)
        {
            this.connection = connection;
        }

        @Override
        public Card getCard()
        {
            return connection;
        }

        @Override
        public int getChannelNumber()
        {
            return 0;
        }

        @Override
        public ResponseAPDU transmit(final CommandAPDU command) throws CardException
        {
            assertFalse(connection.closed);
            assertTrue(connection.exclusive);
            assertTrue(present);
            assertEquals(0xFF, command.getCLA());
            assertEquals(0, command.getP1());
            commands.add(command);
            final Fault fault = inject.apply(commands.size(), command);

            if (fault == Fault.REMOVE)
            {
                present = false;
                throw new CardException("Card removed");
            }
            if (fault == Fault.STATUS)
            {
                return new ResponseAPDU(HEX.parseHex("6f00"));
            }
            if (fault == Fault.REJECT_AUTH)
            {
                assertEquals(0x86, command.getINS());
                return new ResponseAPDU(HEX.parseHex("6300"));
            }

            if (factoryFixture && command.getINS() == 0x86)
            {
                final int sector = Byte.toUnsignedInt(command.getData()[2]) / 4;
                if (!Arrays.equals(slotZero, Arrays.copyOf(blocks[sector * 4 + 3], 6)))
                {
                    authenticatedSector = -1;
                    return new ResponseAPDU(HEX.parseHex("6300"));
                }
            }

            byte[] data = process(command);
            if (fault == Fault.LOSE_ACK)
            {
                assertEquals(0xD6, command.getINS());
                throw new CardException("Update applied, acknowledgement lost");
            }
            if (fault == Fault.LENGTH)
            {
                if (data.length == 0)
                {
                    data = Arrays.copyOf(data, 1);
                }
                else
                {
                    data = Arrays.copyOf(data, data.length - 1);
                }
            }
            if (fault == Fault.FLIP_READ_BYTE)
            {
                assertEquals(0xB0, command.getINS());
                data[0] ^= 1;
            }

            final byte[] reply = Arrays.copyOf(data, data.length + 2);
            reply[data.length] = (byte) 0x90;
            return new ResponseAPDU(reply);
        }

        private byte[] process(final CommandAPDU command)
        {
            final int block = command.getP2();
            final byte[] parameters = command.getData();
            switch (command.getINS())
            {
                case 0x82 ->
                {
                    assertEquals(0, block);
                    assertEquals(0, command.getNe());
                    assertEquals(6, parameters.length);
                    final String key = HEX.formatHex(parameters);
                    assertTrue(key.equals("a0a1a2a3a4a5") || key.equals("d3f7d3f7d3f7")
                            || (factoryFixture && key.equals("ffffffffffff")));
                    slotZero = parameters;
                    authenticatedSector = -1;
                }
                case 0x86 ->
                {
                    assertEquals(0, block);
                    assertEquals(0, command.getNe());
                    assertEquals(5, parameters.length);
                    final int target = Byte.toUnsignedInt(parameters[2]);
                    assertTrue(target < 64);
                    assertArrayEquals(new byte[] {1, 0, (byte) target, 0x60, 0}, parameters);
                    authenticatedSector = target / 4;
                    if (!factoryFixture)
                    {
                        assertTrue(authenticatedSector == 0 || dataBlock(authenticatedSector * 4));
                        final String expectedKey;
                        if (authenticatedSector == 0)
                        {
                            expectedKey = "a0a1a2a3a4a5";
                        }
                        else
                        {
                            expectedKey = "d3f7d3f7d3f7";
                        }
                        assertArrayEquals(HEX.parseHex(expectedKey), slotZero);
                    }
                }
                case 0xB0 ->
                {
                    assertTrue(block > 0 && block < 64);
                    assertEquals(authenticatedSector, block / 4);
                    assertEquals(0, parameters.length);
                    assertEquals(16, command.getNe());
                    final byte[] result = blocks[block].clone();
                    if (factoryFixture && block % 4 == 3)
                    {
                        Arrays.fill(result, 0, 6, (byte) 0);
                        if (result[6] != (byte) 0xFF)
                        {
                            Arrays.fill(result, 10, 16, (byte) 0);
                        }
                    }
                    return result;
                }
                case 0xD6 ->
                {
                    if (factoryFixture)
                    {
                        assertTrue(block > 0 && block < 64);
                        final byte[] trailer = blocks[block / 4 * 4 + 3];
                        assertTrue(trailer[6] == (byte) 0xFF || (block >= 4 && block % 4 != 3 && trailer[9] == 0x40));
                    }
                    else
                    {
                        assertTrue(dataBlock(block), "Write outside the assigned data blocks");
                        assertEquals(0x40, blocks[block / 4 * 4 + 3][9]);
                    }
                    assertEquals(authenticatedSector, block / 4);
                    assertEquals(0, command.getNe());
                    assertEquals(16, parameters.length);
                    blocks[block] = parameters.clone();
                }
                default -> throw new AssertionError("Unexpected instruction " + command.getINS());
            }
            return new byte[0];
        }

        @Override
        public int transmit(final ByteBuffer command, final ByteBuffer response)
        {
            throw new AssertionError("Unexpected buffer command");
        }

        @Override
        public void close()
        {
            throw new AssertionError("Basic channel closes with the connection");
        }
    }
}
