# SocialCard

SocialCard is a Java 25 library for creating NFC Data Exchange Format (NDEF) messages
and reading or writing them through a PC/SC reader. Build and decode messages
offline, then use the same values with NTAG215 or MIFARE Classic 1K cards.

![Demo of a URL written to an NTAG215 and opened on a phone](docs/media/socialcard-demo.gif)

[Watch the 14-second video](docs/media/socialcard-demo.mp4)

## Features

- Combine URI, text, vCard and Wi-Fi records in order.
- Encode short and long records and wrap them in a type-length-value (TLV) structure.
- Discover readers, monitor card presence and select a terminal by name.
- Check capacity and permissions before updating a card and verify the result by reading it back.

## Requirements

Use JDK 25 and Maven 3.9.x to build from source. Check the JDK selected by
`mvn -version` if Maven reports an unsupported release.
Card access also requires a compatible reader, its driver and a running PC/SC
service (Windows Smart Card or Linux `pcscd`). Offline examples need no reader.

## Maven installation

With JDK 25, add this dependency to the `dependencies` section of your
application's `pom.xml`. Maven downloads SocialCard 2.0.2 from Maven Central;
you do not need to clone this repository. Run `mvn clean install` here only if
you want to build and install SocialCard from source.

The application can supply its preferred SLF4J 2.x logging provider.

```xml
<dependency>
    <groupId>io.github.vijiyarathan-rithush</groupId>
    <artifactId>socialcard</artifactId>
    <version>2.0.2</version>
</dependency>
```

## Quick start

[SocialCard 2.0.2 API reference](https://docs.rithush.dev/socialcard/api/2.0.2/index.html)

Save each Java example in its own file using the class name. Run `QuickStart`
to encode a link and decode it back to `[https://example.org]`.

```java
import com.rvi.application.NDefDecoder;
import com.rvi.application.NDefEncoder;

public class QuickStart
{
    public static void main(final String[] args)
    {
        final var message = new NDefEncoder().encodeURI("https://example.org");
        System.out.println(new NDefDecoder().decodeURIs(message));
    }
}
```

## Supported NDEF types

| Value | Record format | Input |
| --- | --- | --- |
| `NDefUri` | Well-known URI (`U`) | Absolute URI such as HTTPS, HTTP, `tel:` or `mailto:`. Web links need a host and must omit credentials. |
| `NDefText` | Well-known text (`T`) | Nonempty UTF-8 text and a BCP 47 language tag of up to 63 ASCII bytes. The creator defaults to `en`. |
| `NDefContact` | `text/vcard` | vCard 4.0 with a first or last name. Email, text phone and HTTP(S) website are optional. |
| `NDefWifi` | `application/vnd.wfa.wsc` | One SSID of 1–32 UTF-8 bytes. Use open access or WPA2-Personal with AES and an 8–63 character printable ASCII passphrase or 64 hex digits. |

The creators validate values on `build()`. The resulting records are immutable.
**Anyone who can read the tag can retrieve the Wi-Fi password.** Use test credentials.

```java
import com.rvi.application.NDefDecoder;
import com.rvi.application.TlvDecoder;
import com.rvi.application.TlvEncoder;
import com.rvi.application.creator.*;
import com.rvi.domain.WifiAuthentication;
import com.rvi.domain.WifiEncryption;

public class Records
{
    public static void main(final String[] args)
    {
        final var link = new NDefUriCreator().uri("https://example.org").build();
        final var text = new NDefTextCreator().text("Grüezi").language("de-CH").build();
        final var contact = new NDefContactCreator()
                .firstName("Alex").lastName("Muster")
                .email("alex@example.org").phone("+41 44 555 0100")
                .website("https://example.org").build();
        final var guest = new NDefWifiCreator()
                .ssid("Guest").password("example-only").build();
        final var open = new NDefWifiCreator().ssid("Lobby")
                .authentication(WifiAuthentication.OPEN)
                .encryption(WifiEncryption.NONE).build();

        final var message = new NDefMessageCreator()
                .add(link).add(text).add(contact).add(guest).add(open).build();
        final byte[] tlv = new TlvEncoder().encode(message);
        final var restored = new TlvDecoder().decode(tlv);
        System.out.println(new NDefDecoder().decode(restored).size());
    }
}
```

This offline example prints `5`. Each Wi-Fi record holds one credential.
`message.data()` returns a copy of the NDEF bytes. The reader service handles TLV
framing and page padding automatically.

## Reading and writing

Call `ReaderService.listReaders()` for exact names. Pass a name to
`ReaderService.create(name)` or use `create()` for the first reader.
Place the intended card on the reader before calling `connect()`, which checks
presence immediately. The following example reads by default.

**Use `--write` only with an approved test card.** It replaces the entire message
and can initialize a factory-blank Classic 1K, changing sector permissions.
Keep just that card in the field until verification finishes.

```java
import com.rvi.service.ReaderService;

public class CardAccess
{
    public static void main(final String[] args)
    {
        try (final var reader = ReaderService.create())
        {
            reader.connect();
            if (args.length == 1 && "--write".equals(args[0]))
            {
                reader.writeURI("https://example.org");
            }
            System.out.println(reader.readURIs());
        }
    }
}
```

Use `write(message)` for a complete message. Each of the following calls reads the card once.

| Method | Result |
| --- | --- |
| `read()` | An `NDefMessage` with validated record structure |
| `readContents()` | An immutable list of typed values in record order |
| `readURIs()` | An immutable list of URI strings, skipping other records |

Only one service can own a reader name at a time. The service serializes I/O.
Closing it releases the connection. Repeated disconnects are safe and a service
can reconnect after disconnecting.

## Reader monitoring

Run `Monitor` and press Enter to stop. This listener only reports events.

```java
import com.rvi.application.IReaderListener;
import com.rvi.application.ReaderMonitor;
import javax.smartcardio.CardTerminal;
import javax.smartcardio.TerminalFactory;

public class Monitor implements IReaderListener
{
    public static void main(final String[] args) throws Exception
    {
        final var readers = TerminalFactory.getDefault().terminals().list();
        if (readers.isEmpty())
        {
            System.out.println("No PC/SC reader found");
            return;
        }
        try (final var monitor = new ReaderMonitor(readers.getFirst(), new Monitor()))
        {
            monitor.start();
            System.in.read();
        }
    }

    @Override
    public void onCardInserted(final CardTerminal terminal)
    {
        System.out.println("Card detected on " + terminal.getName());
    }

    @Override
    public void onCardRemoved(final CardTerminal terminal)
    {
        System.out.println("Card removed");
    }

    @Override
    public void onError(final Exception failure)
    {
        System.err.println(failure.getMessage());
    }
}
```

Callbacks run on a background thread. Keep them short and dispatch UI work to the
UI thread. Use `ReaderService.createForTerminal(terminal)` to open the same reader.
Presence can change before connection. The supplied `ReaderListener` **writes on
every insertion**. A polling or uncaught callback failure triggers `onError` and
stops monitoring. Closing allows an active callback to finish. Create a new monitor to restart.

## Architecture

| Package | Responsibility |
| --- | --- |
| `com.rvi.domain` | Immutable content, message bytes and record validation |
| `com.rvi.application.creator` | Fluent builders for individual records and ordered messages |
| `com.rvi.application` | NDEF and TLV codecs, monitoring, card identification and PC/SC repositories |
| `com.rvi.service` | Connection ownership, reader selection and high-level I/O |

For an existing PC/SC connection, `CardRepositories.forCard(card, readerName)`
selects the repository. The caller owns disconnection and recovery.
`new ReaderRepository(channel)` selects NTAG215 directly and bypasses identification.

## Hardware compatibility

The ACS ACR122U is the reference reader. Current automatic identification and
Classic operations have simulated coverage. Physical acceptance is pending.
The driver-reported answer to reset (ATR) cannot prove chip authenticity.

| Card | Automatic selection | Space for NDEF |
| --- | --- | --- |
| NTAG215 | Ultralight-family ATR, reader name containing `ACR122` and exact NTAG215 version response | With 496 bytes advertised by the capability container, the tag fits 491 NDEF bytes with extended header and terminator. |
| MIFARE Classic 1K | Complete ACR122U-style Classic 1K ATR and compatible storage commands | Each contiguous NFC sector adds 48 bytes. All 15 give 720 TLV bytes. At offset zero, 715 NDEF bytes fit with a terminator or 716 at exact fit. |

**NTAG215.** The NDEF TLV must start at page 4 and end in `FE`. A formatted empty
TLV is writable. Replacing a longer message clears its previous pages. An interrupted
write can leave an empty TLV with a page count for cleanup on a later explicit write.

**Mapped Classic.** The library checks the MAD1 directory CRC, contiguous NFC
allocation, mapping version 1.x and consistent standard access bits. Public Key A
authenticates each sector. A PC/SC exclusive transaction covers inspection,
updates and read-back. Replacement preserves preceding TLVs and skips trailers
and foreign sectors. The writer clears the length, writes the payload, then
commits the length and adds a terminator if space remains. A later non-padding
TLV blocks replacement. Standard read-only sectors can be read.

**Blank Classic.** If directory authentication returns `6300` without data,
`write()` and `writeURI()` check all 16 sectors before initializing. Each data
block except the manufacturer block must be entirely `00` or entirely `FF`,
with factory keys and transport permissions. Initialization preserves block 0
and factory Key B, prepares sectors 1–15 for public NDEF and publishes MAD1 last.
`initializeBlankClassic(message)` explicitly requires a blank card. Reading never formats a card.

## Error handling

| Exception | What to do |
| --- | --- |
| `NDefValueException`, `NDefEncodingException` | Check the field constraints above, URI scheme and nonempty record list. |
| `NDefMessageException`, `TlvException` | Inspect the record format, lengths and terminator. An empty TLV contains no readable message. |
| `CardCapacityException` | Shorten the encoded message. Include TLV overhead, alignment and any Classic prefix in the space calculation. |
| `ReaderServiceException` | Check the PC/SC service, driver, reader name, card presence, permissions and underlying cause. |

Transport and verification failures raise `CardCommunicationException`.
It and `CardCapacityException` both extend `ReaderServiceException`. Catch the
specific exceptions first. The published 2.0.1 API uses `ReaderServiceException`
for communication failures.
Close the service after a transport failure. After a lost response or failed
verification, reconnect to the **intended card** and inspect it before retrying.
The update may already have reached the card. The service does not retry automatically. A partially initialized Classic may
fail the blank-card check and require independent recovery.

## Tests and build

From the repository root, run the tests, the standard build or the unsigned release check.

```sh
mvn clean test
mvn clean verify
mvn -Prelease -Dgpg.skip=true clean verify
```

The release profile also builds source and Javadoc JARs. Tests simulate PC/SC
terminals. The demo `com.rvi.Main` writes a link and text to `ACS ACR122 0`.

For physical acceptance, record reader firmware, driver, card layout and initial
contents. Use separate approved cards for initialization and interruption tests.
Check read-only refusal, replacements across 254/255 TLV length boundaries,
exact fit, overflow and removal during writing. Reconnect, compare bytes with
an independent reader and confirm that protected blocks are unchanged.
Keep payloads and keys out of logs.

## Limitations

- Chunked records, record IDs, UTF-16 text, other MIME types, MAD2/3 and proprietary access profiles are unsupported.
- Typed decoding supports the vCard fields and Wi-Fi modes above. Repeated or unknown vCard properties are rejected.
- Writes are not atomic. Shorter Classic messages can leave old bytes beyond the terminator. Never rely on replacement for secure erasure.
- Phone support varies, especially for Classic. Check tag detection, NDEF reading and the intended app action separately on each target device.

## License

[MIT License](LICENSE) © 2026 Rithush Vijiyarathan
