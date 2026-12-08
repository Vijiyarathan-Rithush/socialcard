package com.rvi.service;

import com.rvi.application.exception.ReaderServiceException;
import com.rvi.domain.NDefMessage;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class ClassicInitializationTest
{
    private static final String URL = "https://rithush.dev";

    @Test
    void initializesOnceAndSupportsOrdinaryWritesAcrossConnections()
    {
        final ClassicTestTerminal card = ClassicTestTerminal.factoryBlank();
        final byte[] manufacturer = card.blocks[0].clone();
        Arrays.fill(card.blocks[4], (byte) 0xff);
        try (var reader = ReaderService.createForTerminal(card))
        {
            reader.connect();
            reader.initializeBlankClassic(reader.encodeURI(URL));
            assertEquals(List.of(URL), reader.readURIs());
        }
        assertArrayEquals(manufacturer, card.blocks[0]);
        assertEquals("a0a1a2a3a4a5787788c1ffffffffffff", ClassicTestTerminal.HEX.formatHex(card.blocks[3]));
        assertEquals("d3f7d3f7d3f77f078840ffffffffffff", ClassicTestTerminal.HEX.formatHex(card.blocks[63]));
        try (var reader = ReaderService.createForTerminal(card))
        {
            reader.connect();
            reader.writeURI("https://example.org");
            assertEquals(List.of("https://example.org"), reader.readURIs());
            final long count = card.attemptedWrites();
            assertThrows(ReaderServiceException.class, () -> reader.initializeBlankClassic(reader.encodeURI(URL)));
            assertEquals(count, card.attemptedWrites());
        }
    }

    @Test
    void lastSectorIsCheckedBeforeAnyUpdate()
    {
        for (int index : List.of(60, 62, 63))
        {
            final ClassicTestTerminal card = ClassicTestTerminal.factoryBlank();
            card.blocks[index][6] ^= 1;
            try (var reader = ReaderService.createForTerminal(card))
            {
                reader.connect();
                assertThrows(ReaderServiceException.class, () -> reader.initializeBlankClassic(reader.encodeURI(URL)));
            }
            assertEquals(0, card.attemptedWrites());
        }
    }

    @Test
    void ordinaryWriteOnBlankCardFailsWithoutWritingAnyBlock()
    {
        final ClassicTestTerminal card = ClassicTestTerminal.factoryBlank();
        try (var reader = ReaderService.createForTerminal(card))
        {
            reader.connect();
            assertThrows(ReaderServiceException.class, () -> reader.writeURI(URL));
        }
        assertEquals(0, card.attemptedWrites());
    }

    @Test
    void readOnBlankCardNeverInitializesIt()
    {
        final ClassicTestTerminal card = ClassicTestTerminal.factoryBlank();
        try (var reader = ReaderService.createForTerminal(card))
        {
            reader.connect();
            assertThrows(ReaderServiceException.class, reader::read);
        }
        assertEquals(0, card.attemptedWrites());
    }

    @Test
    void rejectsAnUnknownSectorKeyWithoutUpdatingAnyBlock()
    {
        final ClassicTestTerminal card = ClassicTestTerminal.factoryBlank();
        card.blocks[3][0] ^= 1;
        try (var reader = ReaderService.createForTerminal(card))
        {
            reader.connect();
            assertThrows(ReaderServiceException.class, () -> reader.initializeBlankClassic(reader.encodeURI(URL)));
        }
        assertEquals(0, card.attemptedWrites());
        assertEquals(List.of(true), card.disconnects);
    }

    @Test
    void directoryAuthenticationFailureDuringVerificationDoesNotStartInitialization()
    {
        final ClassicTestTerminal card = new ClassicTestTerminal();
        card.inject = (i, cmd) ->
        {
            if (card.attemptedWrites() > 0 && cmd.getINS() == 0x86 && cmd.getData()[2] == 1)
            {
                return ClassicTestTerminal.Fault.REJECT_AUTH;
            }
            else
            {
                return ClassicTestTerminal.Fault.NONE;
            }
        };
        try (var reader = ReaderService.createForTerminal(card))
        {
            reader.connect();
            assertThrows(ReaderServiceException.class, () -> reader.writeURI(URL));
        }
        assertTrue(card.attemptedWrites() > 0);
        assertEquals(0x86, card.commands.getLast().getINS());
        assertEquals(List.of(true), card.disconnects);
    }

    @Test
    void sizeIsCheckedBeforeWritingAndAnExactFitCanBeReadBack()
    {
        final ClassicTestTerminal card = ClassicTestTerminal.factoryBlank();
        try (var reader = ReaderService.createForTerminal(card))
        {
            reader.connect();
            final String prefix = "https://example.com/" + "x".repeat(300);
            final String exact = prefix + "x".repeat(716 - reader.encodeURI(prefix).data().length);
            assertThrows(ReaderServiceException.class, () -> reader.initializeBlankClassic(reader.encodeURI(exact + "x")));
            assertEquals(0, card.attemptedWrites());
            final NDefMessage message = reader.encodeURI(exact);
            reader.initializeBlankClassic(message);
            assertEquals(message, reader.read());
        }
    }

    @Test
    void lostAcknowledgementStopsBeforeDirectoryPublication()
    {
        final ClassicTestTerminal card = ClassicTestTerminal.factoryBlank();
        card.inject = (i, cmd) ->
        {
            if (cmd.getINS() == 0xD6)
            {
                return ClassicTestTerminal.Fault.LOSE_ACK;
            }
            else
            {
                return ClassicTestTerminal.Fault.NONE;
            }
        };
        try (var reader = ReaderService.createForTerminal(card))
        {
            reader.connect();
            assertThrows(ReaderServiceException.class, () -> reader.initializeBlankClassic(reader.encodeURI(URL)));
        }
        assertEquals(1, card.attemptedWrites());
        assertArrayEquals(new byte[16], card.blocks[1]);
        assertEquals(List.of(true), card.disconnects);
    }
}
