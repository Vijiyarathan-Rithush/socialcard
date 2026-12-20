package com.rvi.application;

import com.rvi.application.creator.NDefContactCreator;
import com.rvi.application.creator.NDefMessageCreator;
import com.rvi.application.creator.NDefTextCreator;
import com.rvi.application.creator.NDefUriCreator;
import com.rvi.application.creator.NDefWifiCreator;
import com.rvi.application.exception.CardCapacityException;
import com.rvi.application.exception.ReaderServiceException;
import com.rvi.application.exception.TlvException;
import com.rvi.domain.NDefContact;
import com.rvi.domain.NDefMessage;
import com.rvi.domain.NDefText;
import com.rvi.domain.NDefUri;
import com.rvi.domain.NDefWifi;
import com.rvi.domain.exception.NDefMessageException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.smartcardio.*;

import static org.junit.jupiter.api.Assertions.*;

class ReaderRepositoryTest
{
    private final FakeChannel channel = new FakeChannel();
    private final ReaderRepository repository = new ReaderRepository(channel);

    private NDefMessage message()
    {
        return new NDefMessage(new byte[] {(byte) 0xD1, 1, 5, 0x55, 4, 0x61, 0x2E, 0x63, 0x68});
    }

    @Test
    void rejectsNullChannel()
    {
        assertThrows(ReaderServiceException.class, () -> new ReaderRepository(null));
    }

    @Test
    void readsUsingExpectedCommands() throws CardException
    {
        final byte[] expectedData = message().data();
        channel.load(new TlvEncoder().encode(message()));

        final byte[] actualData = repository.read().data();

        assertArrayEquals(expectedData, actualData);
        assertEquals(4, channel.commands.size());
        assertEquals(3, channel.commands.getFirst().getP2());

        for (int index = 0; index < 3; index++)
        {
            final byte page = (byte) (4 + index);
            final byte[] expectedCommand = {(byte) 0xFF, (byte) 0xB0, 0, page, 4};
            final byte[] actualCommand = channel.commands.get(index + 1).getBytes();

            assertArrayEquals(expectedCommand, actualCommand);
        }
    }

    @Test
    void writesBodyBeforeLengthAndVerifies() throws CardException
    {
        final NDefMessage input = message();
        final byte[] expectedInitialPage = {3, 0, (byte) 0xFE, (byte) 0x83};
        final byte[] encoded = new TlvEncoder().encode(input);
        final byte[] expectedFinalPage = Arrays.copyOf(encoded, 4);

        repository.write(input);

        assertEquals(10, channel.commands.size());

        final List<CommandAPDU> writeCommands = channel.commands.subList(2, 6);
        final List<CommandAPDU> readCommands = channel.commands.subList(6, 10);
        final List<Integer> actualPages = writeCommands.stream().map(CommandAPDU::getP2).toList();
        final byte[] actualInitialPage = writeCommands.getFirst().getData();
        final byte[] actualFinalPage = writeCommands.getLast().getData();
        final byte[] actualStoredData = Arrays.copyOfRange(channel.memory, 16, 28);

        assertEquals(List.of(4, 5, 6, 4), actualPages);
        assertArrayEquals(expectedInitialPage, actualInitialPage);
        assertArrayEquals(expectedFinalPage, actualFinalPage);
        assertArrayEquals(encoded, actualStoredData);

        for (final CommandAPDU command : writeCommands)
        {
            assertEquals(0xFF, command.getCLA());
            assertEquals(0xD6, command.getINS());
            assertEquals(0, command.getP1());
            assertEquals(4, command.getNc());
        }

        for (final CommandAPDU command : readCommands)
        {
            assertEquals(0xB0, command.getINS());
        }
    }

    @Test
    void padsLastPageWithoutChangingMessage() throws CardException
    {
        final NDefMessage input = new NDefEncoder().encodeURI("https://a.ch/x");
        final byte[] expectedLastPage = {0x78, (byte) 0xFE, 0, 0};
        Arrays.fill(channel.memory, 20, channel.memory.length, (byte) 0x7F);

        repository.write(input);

        final CommandAPDU lastPageCommand = channel.commands.get(5);
        final byte[] actualLastPage = lastPageCommand.getData();
        final byte[] actualMessage = repository.read().data();

        assertEquals(0xD6, lastPageCommand.getINS());
        assertEquals(7, lastPageCommand.getP2());
        assertArrayEquals(expectedLastPage, actualLastPage);
        assertArrayEquals(input.data(), actualMessage);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 0xFD})
    void rejectsUnsupportedLayoutBeforeWriting(final int type)
    {
        channel.load(new byte[] {(byte) type, 3, 12, 34, 56, (byte) 0xFE});
        final byte[] original = channel.memory.clone();

        assertThrows(TlvException.class, () -> repository.write(message()));
        assertArrayEquals(original, channel.memory);
        assertTrue(channel.commands.stream().noneMatch(command -> command.getINS() == 0xD6));
    }

    @Test
    void rejectsAnExistingMessageWithoutATerminatorBeforeWriting()
    {
        final byte[] encoded = new TlvEncoder().encode(message());
        encoded[encoded.length - 1] = 0;
        channel.load(encoded);

        assertThrows(TlvException.class, () -> repository.write(message()));
        assertTrue(channel.commands.stream().noneMatch(command -> command.getINS() == 0xD6));
    }

    @Test
    void clearsTheOldTailWhenReplacingAnExtendedMessage() throws CardException
    {
        final NDefText text = new NDefTextCreator().text("A".repeat(260)).build();
        final NDefWifi wifi = new NDefWifiCreator().ssid("Guest").password("test-passphrase").build();
        final NDefMessage previous = new NDefMessageCreator().add(text).add(wifi).build();
        repository.write(previous);
        final int previousLength = new TlvEncoder().encode(previous).length;
        final int previousPagesEnd = 16 + (previousLength + 3) / 4 * 4;
        channel.memory[previousPagesEnd] = 0x55;

        final NDefMessage replacement = message();
        final byte[] replacementData = new TlvEncoder().encode(replacement);
        repository.write(replacement);

        assertEquals(replacement, repository.read());
        assertArrayEquals(new byte[previousPagesEnd - 16 - replacementData.length],
                Arrays.copyOfRange(channel.memory, 16 + replacementData.length, previousPagesEnd));
        assertEquals(0x55, channel.memory[previousPagesEnd]);
    }

    @Test
    void retriesClearingTheOldTailAfterAnInterruptedWrite() throws CardException
    {
        final NDefText text = new NDefTextCreator().text("A".repeat(40)).build();
        final NDefMessage previous = new NDefMessageCreator().add(text).build();
        repository.write(previous);
        final int previousLength = new TlvEncoder().encode(previous).length;
        final int previousPagesEnd = 16 + (previousLength + 3) / 4 * 4;
        final NDefMessage replacement = message();
        final byte[] replacementData = new TlvEncoder().encode(replacement);
        channel.failAt = channel.commands.size() + 7;

        assertThrows(ReaderServiceException.class, () -> repository.write(replacement));
        assertArrayEquals(new byte[] {3, 0, (byte) 0xFE},
                Arrays.copyOfRange(channel.memory, 16, 19));

        channel.failAt = -1;
        final ReaderRepository retry = new ReaderRepository(channel);
        retry.write(replacement);

        assertEquals(replacement, retry.read());
        assertArrayEquals(new byte[previousPagesEnd - 16 - replacementData.length],
                Arrays.copyOfRange(channel.memory, 16 + replacementData.length, previousPagesEnd));
    }

    @Test
    void handlesShortTlvNearTheLengthBoundary() throws CardException
    {
        final String url = "https://a.ch/" + "a".repeat(244);
        final NDefMessage input = new NDefEncoder().encodeURI(url);

        repository.write(input);

        final byte[] actual = repository.read().data();
        final int highestPage = channel.commands.stream().mapToInt(CommandAPDU::getP2).max().orElseThrow();

        assertArrayEquals(input.data(), actual);
        assertEquals(68, highestPage);

        for (final CommandAPDU command : channel.commands)
        {
            final int page = command.getP2();

            assertTrue(page >= 3 && page <= 127);
        }
    }

    @Test
    void rejectsNullBeforeCommunication()
    {
        assertThrows(ReaderServiceException.class, () -> repository.write(null));
        assertTrue(channel.commands.isEmpty());
    }

    @ParameterizedTest
    @CsvSource({"0,9", "3,0", "3,255"})
    void rejectsUnsupportedFirstPage(final int type, final int length)
    {
        final byte[] firstPage = {(byte) type, (byte) length, 0, 0};
        channel.load(firstPage);

        assertThrows(TlvException.class, repository::read);
        assertTrue(channel.commands.size() <= 2);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 3, 5})
    void rejectsUnexpectedResponseLength(final int length)
    {
        channel.readLength = length;

        assertThrows(ReaderServiceException.class, repository::read);
        assertEquals(1, channel.commands.size());
    }

    @ParameterizedTest
    @ValueSource(ints = {0x6300, 0x6982, 0x6A82})
    void stopsOnReadStatusFailure(final int status)
    {
        channel.failAt = 1;
        channel.status = status;

        assertThrows(ReaderServiceException.class, repository::read);
        assertEquals(1, channel.commands.size());
    }

    @ParameterizedTest
    @ValueSource(ints = {3, 4, 6})
    void stopsOnWriteStatusFailure(final int position)
    {
        final NDefMessage input = message();
        channel.failAt = position;

        assertThrows(ReaderServiceException.class, () -> repository.write(input));
        assertEquals(position, channel.commands.size());

        for (final CommandAPDU command : channel.commands.subList(2, channel.commands.size()))
        {
            assertEquals(0xD6, command.getINS());
        }
    }

    @Test
    void propagatesDisconnectionWithoutRetry()
    {
        final NDefMessage input = message();
        final CardException expected = channel.disconnection;
        channel.disconnectAt = 2;

        final ReaderServiceException actual = assertThrows(ReaderServiceException.class, () -> repository.write(input));

        assertSame(expected, actual.getCause());
        assertEquals(2, channel.commands.size());
    }

    @Test
    void rejectsPartialRead()
    {
        channel.load(new TlvEncoder().encode(message()));
        channel.failAt = 2;

        assertThrows(ReaderServiceException.class, repository::read);
        assertEquals(2, channel.commands.size());
    }

    @Test
    void failsWhenVerificationCannotRead()
    {
        final NDefMessage input = message();
        channel.failAt = 7;

        assertThrows(ReaderServiceException.class, () -> repository.write(input));
        assertEquals(7, channel.commands.size());
    }

    @Test
    void detectsDifferentReadBackData()
    {
        final NDefMessage input = message();
        channel.corrupt = true;

        final ReaderServiceException actual = assertThrows(ReaderServiceException.class, () -> repository.write(input));

        assertEquals("Verification failed", actual.getMessage());
    }

    @Test
    void rejectsCorruptedStoredMessage()
    {
        final byte[] encoded = new TlvEncoder().encode(message());
        encoded[2] = 0;
        channel.load(encoded);

        assertThrows(NDefMessageException.class, repository::read);
    }

    @Test
    void roundTripsTheLargestMessageWithTerminator() throws CardException
    {
        final NDefMessage input = new NDefEncoder().encodeURI("https://a.ch/" + "x".repeat(478));

        assertEquals(491, input.data().length);
        repository.write(input);

        assertArrayEquals(input.data(), repository.read().data());
        assertEquals(127, channel.commands.stream().mapToInt(CommandAPDU::getP2).max().orElseThrow());
    }

    @Test
    void rejectsOverflowBeforeAnyWrite()
    {
        final NDefMessage input = new NDefEncoder().encodeURI("https://a.ch/" + "x".repeat(479));

        assertThrows(CardCapacityException.class, () -> repository.write(input));
        assertEquals(1, channel.commands.size());
        assertEquals(0xB0, channel.commands.getFirst().getINS());
    }

    @Test
    void rejectsOversizedStoredLengthBeforeReadingTheBody()
    {
        channel.load(new byte[] {3, (byte) 0xFF, 1, (byte) 0xF4});

        assertThrows(CardCapacityException.class, repository::read);
        assertEquals(2, channel.commands.size());
    }

    @ParameterizedTest
    @ValueSource(ints = {0x0F, 0x01, 0xF0})
    void rejectsRestrictedAccessBeforeWriting(final int access)
    {
        channel.memory[15] = (byte) access;

        assertThrows(ReaderServiceException.class, () -> repository.write(message()));
        assertEquals(1, channel.commands.size());
    }

    @Test
    void allowsReadingAReadOnlyTag() throws CardException
    {
        channel.memory[15] = 0x0F;
        channel.load(new TlvEncoder().encode(message()));

        assertArrayEquals(message().data(), repository.read().data());
    }

    @ParameterizedTest
    @CsvSource({"12,0", "13,32", "14,0", "14,109"})
    void rejectsInvalidCapabilityContainer(final int offset, final int value)
    {
        channel.memory[offset] = (byte) value;

        assertThrows(ReaderServiceException.class, () -> repository.write(message()));
        assertEquals(1, channel.commands.size());
    }

    @Test
    void roundTripsMixedCreatorContentWithExtendedTlv() throws CardException
    {
        final NDefUri uri = new NDefUriCreator().uri("tel:+41791234567").build();
        final NDefText text = new NDefTextCreator().text("Hallo".repeat(30)).build();
        final NDefContact contact = new NDefContactCreator().firstName("Rithush").build();
        final NDefWifi wifi = new NDefWifiCreator().ssid("WLAN").password("password").build();
        final NDefMessage message = new NDefMessageCreator().add(uri).add(text).add(contact).add(wifi).build();

        assertTrue(message.data().length >= 255);
        repository.write(message);

        assertEquals(0xFF, Byte.toUnsignedInt(channel.memory[17]));
        assertArrayEquals(message.data(), repository.read().data());
    }

    @Test
    void stopsAtAnUnexpectedWriteResponseEvenWithSuccessStatus()
    {
        channel.writeResponseLength = 1;
        assertThrows(ReaderServiceException.class, () -> repository.write(message()));
        assertEquals(3, channel.commands.size());
    }

    @ParameterizedTest
    @ValueSource(ints = {0x80, 0x81, 0xFD})
    void refusesInvalidRecoveryCountsBeforeUpdatingMemory(final int count)
    {
        channel.memory[19] = (byte) count;
        if (count == 0xFD)
        {
            assertThrows(CardCapacityException.class, () -> repository.write(message()));
        }
        else
        {
            assertThrows(TlvException.class, () -> repository.write(message()));
        }
        assertEquals(2, channel.commands.size());
        assertTrue(channel.commands.stream().noneMatch(command -> command.getINS() == 0xD6));
    }

    private static class FakeChannel extends CardChannel
    {
        private final byte[] memory = new byte[520];
        private final List<CommandAPDU> commands = new ArrayList<>();
        private final CardException disconnection = new CardException("Card removed");

        private int failAt = -1;
        private int disconnectAt = -1;
        private int status = 0x6982;
        private int readLength = 4;
        private int writeResponseLength;
        private boolean corrupt;

        FakeChannel()
        {
            memory[12] = (byte) 0xE1;
            memory[13] = 0x10;
            memory[14] = 0x3E;
            memory[16] = 3;
            memory[18] = (byte) 0xFE;
        }

        void load(final byte[] data)
        {
            System.arraycopy(data, 0, memory, 16, data.length);
        }

        @Override
        public ResponseAPDU transmit(final CommandAPDU command) throws CardException
        {
            commands.add(command);
            final int commandNumber = commands.size();

            if (commandNumber == disconnectAt)
            {
                throw disconnection;
            }

            if (commandNumber == failAt)
            {
                return response(new byte[0], status);
            }

            final int page = command.getP2();
            final int offset = page * 4;
            final int instruction = command.getINS();

            if (instruction == 0xD6)
            {
                final byte[] data = command.getData();
                System.arraycopy(data, 0, memory, offset, data.length);

                return response(new byte[writeResponseLength], 0x9000);
            }

            if (instruction == 0xB0)
            {
                final byte[] data = Arrays.copyOfRange(memory, offset, offset + readLength);

                if (corrupt && page == 5 && data.length == 4)
                {
                    data[3] ^= 1;
                }

                return response(data, 0x9000);
            }

            throw new AssertionError("Unexpected instruction: " + instruction);
        }

        private ResponseAPDU response(final byte[] data, final int status)
        {
            final byte[] result = Arrays.copyOf(data, data.length + 2);
            result[data.length] = (byte) (status >>> 8);
            result[data.length + 1] = (byte) status;

            return new ResponseAPDU(result);
        }

        @Override
        public Card getCard()
        {
            return null;
        }

        @Override
        public int getChannelNumber()
        {
            return 0;
        }

        @Override
        public void close()
        {
        }

        @Override
        public int transmit(ByteBuffer command, ByteBuffer response)
        {
            throw new UnsupportedOperationException();
        }
    }
}