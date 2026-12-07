package com.rvi.service;

import com.rvi.application.exception.CardCapacityException;
import com.rvi.application.exception.ReaderServiceException;
import com.rvi.application.exception.TlvException;
import com.rvi.domain.NDefMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.smartcardio.CardException;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static com.rvi.service.ClassicTestTerminal.FIRST_SECTOR;
import static com.rvi.service.ClassicTestTerminal.LAST_SECTOR;
import static com.rvi.service.ClassicTestTerminal.Fault;
import static org.junit.jupiter.api.Assertions.*;

final class ClassicConnectionTest
{
    private static final String SHORT_URI = "https://short.example";
    private static final String LONG_URI = "https://example.org/" + "x".repeat(265);

    @Test
    void releasesReaderWhenValidationAndEndingExclusiveAccessBothFail()
    {
        final ClassicTestTerminal terminal = new ClassicTestTerminal();
        terminal.blocks[1][0] ^= 1;
        terminal.failEndExclusive = true;
        try (final IReaderService first = ReaderService.createForTerminal(terminal);
             final IReaderService second = ReaderService.createForTerminal(terminal))
        {
            first.connect();
            final ReaderServiceException failure = assertThrows(ReaderServiceException.class, first::read);
            final Throwable validation = failure.getCause().getCause();
            assertInstanceOf(ReaderServiceException.class, validation);
            assertInstanceOf(CardException.class, validation.getSuppressed()[0]);
            assertEquals(List.of(true), terminal.disconnects);
            assertEquals(0, terminal.attemptedWrites());
            second.connect();
        }
    }

    @Test
    void roundTripsThroughThePublicApiAndPreservesEveryUnallocatedBlock()
    {
        final ClassicTestTerminal terminal = new ClassicTestTerminal();
        final byte[][] before = terminal.snapshot();
        final int dataStart = FIRST_SECTOR * 4;

        try (final IReaderService service = ReaderService.createForTerminal(terminal))
        {
            service.connect();
            assertEquals(List.of("https://a"), service.readURIs());
            service.writeURI(LONG_URI);
            assertEquals(List.of(LONG_URI), service.readURIs());
            assertEquals(0xFF, Byte.toUnsignedInt(terminal.blocks[dataStart][2]));
            service.writeURI(SHORT_URI);
            assertEquals(List.of(SHORT_URI), service.readURIs());
            assertTrue(Byte.toUnsignedInt(terminal.blocks[dataStart][2]) < 0xFF);
            assertEquals(0, terminal.blocks[dataStart][0]); // Prefix NULL TLV survived each replacement.
        }

        terminal.assertProtectedBlocks(before);
        assertEquals(terminal.beginCount, terminal.endCount);
        assertEquals(List.of(false), terminal.disconnects);
    }

    @Test
    void initializesAnEmptyTagAndUsesAnExactFitWithoutWritingAnotherSector()
    {
        final ClassicTestTerminal terminal = new ClassicTestTerminal();
        final int start = FIRST_SECTOR * 4;
        Arrays.fill(terminal.blocks[start], (byte) 0);
        terminal.blocks[start][1] = 3;
        terminal.blocks[start][3] = (byte) 0xFE;
        final byte[][] before = terminal.snapshot();

        try (final IReaderService service = ReaderService.createForTerminal(terminal))
        {
            service.connect();
            assertThrows(TlvException.class, service::read);
            // Seven sectors, one NULL TLV and a four-byte extended header leave 331 NDEF bytes.
            final int extra = 331 - service.encodeURI(LONG_URI).data().length;
            final String full = LONG_URI + "x".repeat(extra);
            final NDefMessage message = service.encodeURI(full);
            assertEquals(331, message.data().length);
            service.write(message);
            assertEquals(List.of(full), service.readURIs());
            assertEquals((byte) 'x', terminal.blocks[LAST_SECTOR * 4 + 2][15]);
            final long writes = terminal.attemptedWrites();
            assertThrows(CardCapacityException.class, () -> service.writeURI(full + "x"));
            assertEquals(writes, terminal.attemptedWrites());
        }

        terminal.assertProtectedBlocks(before);
    }

    @Test
    void readsReadOnlyCardsAndRefusesAllWriteCommands()
    {
        final ClassicTestTerminal terminal = new ClassicTestTerminal();
        for (int sector = FIRST_SECTOR; sector <= LAST_SECTOR; sector++)
        {
            terminal.setPermissions(sector, "078F0F43");
        }

        try (final IReaderService service = ReaderService.createForTerminal(terminal))
        {
            service.connect();
            assertEquals(List.of("https://a"), service.readURIs());
            assertThrows(ReaderServiceException.class, () -> service.writeURI(SHORT_URI));
            assertEquals(0, terminal.attemptedWrites());
        }
    }

    @Test
    void rejectsDamagedMadInconsistentAccessAndPostNdefTlvsWithoutAnyWrite()
    {
        final List<Consumer<ClassicTestTerminal>> corruptions = List.of(
                terminal -> terminal.blocks[1][0] ^= 1,
                terminal -> terminal.setPermissions(0, "787788C2"),
                terminal -> terminal.blocks[LAST_SECTOR * 4 + 3][6] ^= 1,
                terminal -> terminal.setPermissions(LAST_SECTOR, "078F0F43"),
                terminal -> terminal.setPermissions(LAST_SECTOR, "7F078841")
        );

        for (final Consumer<ClassicTestTerminal> corrupt : corruptions)
        {
            final ClassicTestTerminal terminal = new ClassicTestTerminal();
            corrupt.accept(terminal);
            final byte[][] before = terminal.snapshot();
            try (final IReaderService service = ReaderService.createForTerminal(terminal))
            {
                service.connect();
                assertThrows(ReaderServiceException.class, () -> service.writeURI(SHORT_URI));
            }
            assertEquals(0, terminal.attemptedWrites());
            assertTrue(Arrays.deepEquals(before, terminal.blocks));
        }

        final ClassicTestTerminal terminal = new ClassicTestTerminal();
        final byte[] following = ClassicTestTerminal.HEX.parseHex("fd01a5fe");
        System.arraycopy(following, 0, terminal.blocks[FIRST_SECTOR * 4], 9, following.length);
        try (final IReaderService service = ReaderService.createForTerminal(terminal))
        {
            service.connect();
            assertEquals(List.of("https://a"), service.readURIs());
            assertThrows(TlvException.class, () -> service.writeURI(SHORT_URI));
            assertEquals(0, terminal.attemptedWrites());
        }
    }

    @Test
    void stopsAtEveryFailedApduFromPreflightToTheLastReadBackBlock()
    {
        final ClassicTestTerminal reference = new ClassicTestTerminal();
        try (final IReaderService service = ReaderService.createForTerminal(reference))
        {
            service.connect();
            service.writeURI(LONG_URI);
        }

        for (int position = 1; position <= reference.commands.size(); position++)
        {
            final int failAt = position;
            final ClassicTestTerminal terminal = new ClassicTestTerminal();
            final byte[][] before = terminal.snapshot();
            terminal.inject = (index, command) ->
            {
                if (index == failAt)
                {
                    return Fault.STATUS;
                }
                else
                {
                    return Fault.NONE;
                }
            };
            try (final IReaderService service = ReaderService.createForTerminal(terminal))
            {
                service.connect();
                final ReaderServiceException failure = assertThrows(ReaderServiceException.class,
                        () -> service.writeURI(LONG_URI), "Expected failure at APDU " + position);
                assertInstanceOf(CardException.class, failure.getCause());
                assertThrows(ReaderServiceException.class, service::read);
                assertEquals(position, terminal.commands.size(), "A failed command must never be retried");
                assertEquals(reference.commands.subList(0, position), terminal.commands);
                assertEquals(List.of(true), terminal.disconnects);
                assertEquals(1, terminal.endCount);
            }
            if (terminal.attemptedWrites() == 0)
            {
                assertTrue(Arrays.deepEquals(before, terminal.blocks));
            }
            terminal.assertProtectedBlocks(before);
            try (final IReaderService next = ReaderService.createForTerminal(terminal))
            {
                next.connect();
                assertEquals(position, terminal.commands.size()); // New connection has not resumed the update.
            }
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0x82, 0x86, 0xB0, 0xD6})
    void rejectsAnUnexpectedDataLengthEvenWhenTheStatusIsSuccessful(final int instruction)
    {
        final ClassicTestTerminal terminal = new ClassicTestTerminal();
        terminal.inject = (index, command) ->
        {
            if (command.getINS() == instruction)
            {
                return Fault.LENGTH;
            }
            else
            {
                return Fault.NONE;
            }
        };

        try (final IReaderService service = ReaderService.createForTerminal(terminal))
        {
            service.connect();
            final ReaderServiceException failure = assertThrows(ReaderServiceException.class,
                    () -> service.writeURI(LONG_URI));
            assertInstanceOf(CardException.class, failure.getCause());
            assertEquals(instruction, terminal.commands.getLast().getINS());
            assertEquals(List.of(true), terminal.disconnects);
            assertThrows(ReaderServiceException.class, service::read);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {1, FIRST_SECTOR * 4})
    void rejectsCorruptDirectoryOrDataDuringReadBack(final int corruptedBlock)
    {
        final ClassicTestTerminal terminal = new ClassicTestTerminal();
        terminal.inject = (index, command) ->
        {
            if (terminal.attemptedWrites() > 0 && command.getINS() == 0xB0 && command.getP2() == corruptedBlock)
            {
                return Fault.FLIP_READ_BYTE;
            }
            else
            {
                return Fault.NONE;
            }
        };
        try (final IReaderService service = ReaderService.createForTerminal(terminal))
        {
            service.connect();
            final ReaderServiceException failure = assertThrows(ReaderServiceException.class,
                    () -> service.writeURI(SHORT_URI));
            assertInstanceOf(CardException.class, failure.getCause());
            assertTrue(terminal.attemptedWrites() > 0);
            assertEquals(List.of(true), terminal.disconnects);
            assertThrows(ReaderServiceException.class, service::read);
        }
    }

    @Test
    void dropsTheConnectionAfterALostWriteAcknowledgementAndAllowsInspection()
    {
        final ClassicTestTerminal terminal = new ClassicTestTerminal();
        terminal.inject = (index, command) ->
        {
            if (command.getINS() == 0xD6)
            {
                return Fault.LOSE_ACK;
            }
            else
            {
                return Fault.NONE;
            }
        };
        try (final IReaderService service = ReaderService.createForTerminal(terminal))
        {
            service.connect();
            assertThrows(ReaderServiceException.class, () -> service.writeURI(SHORT_URI));
            assertThrows(ReaderServiceException.class, service::read);
            assertEquals(1, terminal.attemptedWrites());
            assertEquals(0, terminal.blocks[FIRST_SECTOR * 4][2]); // The invalidation reached the card.
            assertEquals(List.of(true), terminal.disconnects);
            service.connect();
            assertEquals(1, terminal.attemptedWrites());
        }
    }

    @Test
    void removalDuringPayloadDoesNotResumeWhenAnotherCardIsInserted()
    {
        final ClassicTestTerminal reader = new ClassicTestTerminal();
        final byte[][] replacement = reader.snapshot();
        reader.inject = (index, command) ->
        {
            if (command.getINS() == 0xD6 && reader.attemptedWrites() == 3)
            {
                return Fault.REMOVE;
            }
            else
            {
                return Fault.NONE;
            }
        };

        try (final IReaderService service = ReaderService.createForTerminal(reader))
        {
            service.connect();
            assertThrows(ReaderServiceException.class, () -> service.writeURI(LONG_URI));
            assertFalse(reader.present);
            assertEquals(0, reader.blocks[FIRST_SECTOR * 4][2]); // Earlier length invalidation succeeded.
            assertEquals(List.of(true), reader.disconnects);

            for (int block = 0; block < replacement.length; block++)
            {
                reader.blocks[block] = replacement[block].clone();
            }
            reader.present = true;
            assertThrows(ReaderServiceException.class, service::read);
            service.connect();
            assertEquals(List.of("https://a"), service.readURIs());
            assertEquals(3, reader.attemptedWrites());
            assertTrue(Arrays.deepEquals(replacement, reader.blocks));
        }
    }

    @Test
    void releasesTheReaderAfterRemovalEvenIfResetFailsAndRequiresExplicitReconnection()
    {
        final ClassicTestTerminal terminal = new ClassicTestTerminal();
        terminal.inject = (index, command) ->
        {
            if (command.getINS() == 0x86)
            {
                return Fault.REMOVE;
            }
            else
            {
                return Fault.NONE;
            }
        };
        terminal.failDisconnect = true;
        try (final IReaderService first = ReaderService.createForTerminal(terminal);
             final IReaderService next = ReaderService.createForTerminal(terminal))
        {
            first.connect();
            assertThrows(ReaderServiceException.class, next::connect);
            final ReaderServiceException failure = assertThrows(ReaderServiceException.class, first::read);
            assertInstanceOf(CardException.class, failure.getCause());
            assertEquals(1, failure.getCause().getSuppressed().length);
            assertThrows(ReaderServiceException.class, first::read);
            assertThrows(ReaderServiceException.class, next::connect); // Card is absent.
            terminal.present = true;
            terminal.failDisconnect = false;
            terminal.inject = (index, command) -> Fault.NONE;
            next.connect();
            assertEquals(List.of("https://a"), next.readURIs());
            assertEquals(0, terminal.attemptedWrites());
            assertEquals(2, terminal.connections);
        }
    }
}
