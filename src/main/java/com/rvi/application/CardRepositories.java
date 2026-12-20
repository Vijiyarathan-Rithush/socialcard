package com.rvi.application;

import com.rvi.application.exception.ReaderServiceException;

import javax.smartcardio.ATR;
import javax.smartcardio.Card;
import javax.smartcardio.CardChannel;
import javax.smartcardio.CardException;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Selects an NDEF storage mapping for an already connected PC/SC card.
 *
 * <p>The factory checks the reader-reported card profile and, for NTAG215,
 * the product version. Identification does not establish chip authenticity.
 * Most applications should use {@link com.rvi.service.ReaderService} to
 * manage the connection and select the repository automatically.
 *
 * <p>The returned repository borrows the supplied connection. Keep it open
 * for the entire operation and release it when finished.
 *
 * @see com.rvi.service.IReaderService
 */
public final class CardRepositories
{
    private static final int SUCCESS_STATUS = 0x9000;
    private static final String ACR122_READER_MARKER = "ACR122";

    // ACR122U API 2.04, Table 2. These complete frames include the PC/SC RID,
    // ISO 14443-A Part 3 standard byte, card name, reserved bytes and XOR check byte.
    private static final HexFormat HEX = HexFormat.of();
    private static final byte[] CLASSIC_1K = HEX.parseHex("3b8f8001804f0ca000000306030001000000006a");
    private static final byte[] ULTRALIGHT = HEX.parseHex("3b8f8001804f0ca0000003060300030000000068");

    // ACR122U Direct Transmit, PN532 InCommunicateThru, NTAG GET_VERSION.
    private static final CommandAPDU GET_VERSION = new CommandAPDU(HEX.parseHex("ff00000003d44260"));
    private static final byte[] NTAG215_VERSION = HEX.parseHex("d543000004040201001103");

    private CardRepositories()
    {
    }

    /**
     * Identifies the layout without changing card memory. Supports the ACR122U storage-card ATR
     * for Classic 1K, and its Ultralight-family ATR with an NTAG215 product response on an ACR122U.
     * The caller owns the connection and must keep it open until all operations finish.
     * @param card active PC/SC connection
     * @param readerName exact name of the connected terminal
     * @return repository scoped to this connection
     * @throws ReaderServiceException for missing identification data or unsupported layouts
     * @throws CardException if the version probe fails to communicate
     */
    public static IReaderRepository forCard(final Card card, final String readerName) throws CardException
    {

        if (card == null || readerName == null || readerName.isBlank())
        {
            throw new ReaderServiceException("An active card and reader name are required");
        }

        final CardChannel channel = card.getBasicChannel();
        final ATR atr = card.getATR();
        final byte[] bytes = atrBytes(atr);

        if (Arrays.equals(CLASSIC_1K, bytes))
        {
            return new MifareClassicRepository(card, channel);
        }

        if (Arrays.equals(ULTRALIGHT, bytes) && isAcr122Reader(readerName))
        {
            final ResponseAPDU response = channel.transmit(GET_VERSION);

            if (isNtag215Response(response))
            {
                return new ReaderRepository(channel);
            }

            throw new ReaderServiceException("The reader could not confirm the NTAG215 product version");
        }

        throw new ReaderServiceException("Unsupported storage-card ATR or reader identification profile");
    }

    private static byte[] atrBytes(final ATR atr)
    {

        if (atr == null)
        {
            return new byte[0];
        }
        return atr.getBytes();
    }

    private static boolean isAcr122Reader(final String readerName)
    {
        return readerName.toUpperCase(Locale.ROOT).contains(ACR122_READER_MARKER);
    }

    private static boolean isNtag215Response(final ResponseAPDU response)
    {

        if (response.getSW() != SUCCESS_STATUS)
        {
            return false;
        }
        return Arrays.equals(NTAG215_VERSION, response.getData());
    }
}
