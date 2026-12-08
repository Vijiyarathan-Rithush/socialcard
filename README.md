<div align="center">

# SocialCard

A Java 25 library for creating, reading and writing NDEF messages through a PC/SC reader. Supports NTAG215 and MIFARE Classic 1K.

![Java](https://img.shields.io/badge/Java-25-111111?style=for-the-badge)
[![Maven Central](https://img.shields.io/maven-central/v/io.github.vijiyarathan-rithush/socialcard?style=for-the-badge&color=111111&label=Maven%20Central)](https://central.sonatype.com/artifact/io.github.vijiyarathan-rithush/socialcard)
[![License](https://img.shields.io/badge/License-MIT-111111?style=for-the-badge)](LICENSE)
[![Documentation](https://img.shields.io/badge/Documentation-Read%20the%20docs-111111?style=for-the-badge)](https://docs.rithush.dev/socialcard/)

</div>

## Illustrated demo

[![Animated demo showing SocialCard writing a URL to an NTAG215 and opening it on a phone](docs/media/socialcard-demo.gif)](docs/media/socialcard-demo.mp4?raw=true)

[Watch or download the 14-second MP4](docs/media/socialcard-demo.mp4?raw=true).

## What it does

SocialCard connects to an NFC card through a PC/SC reader and stores NDEF messages
containing links, text, contacts or Wi-Fi credentials. Use it as a Maven dependency
in a desktop application, service or any other Java project.

- Create immutable domain objects with separate fluent `Creator` classes.
- Combine different content types in one message, preserving their order.
- Write a link with `writeURI()` and read links as strings with `readURIs()`.
- Decode supported records into typed content with `readContents()` or `NDefDecoder`.
- Discover readers and monitor card insertion and removal.
- Read and write cards through a service with automatic connection cleanup.
- Encode short and long NDEF payloads and standard or extended TLV lengths.
- Check the card's advertised capacity and verify each write by reading it back.

## Requirements

- Java 25 or later.
- A compatible PC/SC NFC reader with its drivers and PC/SC service available.
- A supported NTAG215 or, on this branch, a MAD1-formatted Classic 1K. Writing requires a writable NDEF allocation.

Creating and encoding messages does not require hardware. Card access does.
Earlier releases were exercised with an ACS ACR122U and NTAG215. The new automatic identification and Classic transport have been tested with simulated readers. Physical acceptance is pending.

## MIFARE Classic on this branch

On an already mapped card, use the same `ReaderService.create()`, `connect()`, `writeURI()` and `readURIs()` calls shown below. Build this checkout with JDK 25 for the explicit-only behavior described here.

- Classic identification requires the complete ACR122U-style PC/SC Classic 1K storage-card ATR. The directory, sector access conditions, mapping version and NDEF allocation are checked on every operation. An ATR identifies a driver-reported profile and cannot establish chip authenticity.
- For NTAG215 automatic selection, this branch recognises the Ultralight-family ATR on ACR122-named readers and requests the NTAG215 product version. Drivers exposing another ATR, reader name or command set can now fail at connection time. Applications managing a known NTAG215 themselves can still use the original `ReaderRepository(CardChannel)`.
- Each contiguous MAD1 NFC sector contributes 48 bytes. All 15 sectors provide 720 bytes for TLVs. With the mandatory NDEF TLV at offset zero, an extended header leaves space for 715 message bytes plus a terminator, or 716 bytes at exact fit. Other applications and TLVs can reduce that space.
- Standard read-only sectors can be read. Updating an existing NDEF message requires a consistent writable allocation and a supported existing NDEF TLV. A following application TLV blocks replacement. Shrinking a message can leave earlier payload bytes beyond its new terminator.
- A successful write includes read-back verification. If communication fails, the owned connection requests a reset and releases its reader lock. Present the intended card again, reconnect and inspect its contents before deciding whether to write. An interrupted update may already have reached the card.
- An ordinary `write(message)` or `writeURI(uri)` replaces NDEF on an already mapped card. If the existing mapping cannot be opened for writing, the operation fails without trying to initialize the card. For a factory-blank Classic 1K, call `initializeBlankClassic(message)` explicitly from Java.
- For digital business cards intended for diverse phones, the NFC Forum Type 2 layout on NTAG215 has broader interoperability. Test the intended phone, app and record type.

Read the [specification coverage](docs/classic-transport.md), [Classic hardware acceptance plan and mobile platform references](docs/classic-hardware-acceptance.md) and [published SocialCard guides](https://docs.rithush.dev/socialcard/).

## Installation

Add SocialCard `2.0.1` to your application's `pom.xml`. The published 2.0.1 artifact can still initialize a factory-blank Classic card during an ordinary write. The explicit-only change described above is not in that artifact.

```xml
<dependency>
    <groupId>io.github.vijiyarathan-rithush</groupId>
    <artifactId>socialcard</artifactId>
    <version>2.0.1</version>
</dependency>
```

SocialCard uses the SLF4J API. Applications choose their own logging implementation.

Follow [Getting started](https://docs.rithush.dev/socialcard/getting-started/) for a complete Java example, or browse the [API reference](https://docs.rithush.dev/socialcard/reference/) for examples by type.

## Quick start

Place a card on the reader before running this example:

```java
import com.rvi.service.IReaderService;
import com.rvi.service.ReaderService;

public final class SocialCardExample
{
    public static void main(final String[] args)
    {
        try (final IReaderService service = ReaderService.create())
        {
            service.connect();
            service.writeURI("https://rithush.dev");
            System.out.println(service.readURIs());
        }
    }
}
```

`ReaderService.create()` selects the first reader. Use
`ReaderService.create("Exact Reader Name")` to select a reader by name.
Creating a service does not open a connection; `connect()` does.
Use `ReaderService.listReaders()` to get exact reader names without a card.

`connect()` fails immediately if the reader or card is unavailable. `close()` calls
`disconnect()` automatically. You can also call `disconnect()` explicitly; repeated
calls are safe, and the service can reconnect afterward. Only one SocialCard-owned
connection per reader can be open at a time.

## Create content

```java
import com.rvi.application.creator.NDefContactCreator;
import com.rvi.application.creator.NDefMessageCreator;
import com.rvi.application.creator.NDefTextCreator;
import com.rvi.application.creator.NDefUriCreator;
import com.rvi.application.creator.NDefWifiCreator;
import com.rvi.domain.NDefContact;
import com.rvi.domain.NDefMessage;
import com.rvi.domain.NDefText;
import com.rvi.domain.NDefUri;
import com.rvi.domain.NDefWifi;
import com.rvi.domain.WifiAuthentication;
import com.rvi.domain.WifiEncryption;

final NDefUri website = new NDefUriCreator().uri("https://rithush.dev").build();
final NDefUri phone = new NDefUriCreator().uri("tel:+41791234567").build();
final NDefUri email = new NDefUriCreator().uri("mailto:hello@rithush.dev").build();
final NDefText text = new NDefTextCreator().text("Hello from SocialCard").language("en").build();
final NDefContact contact = new NDefContactCreator().firstName("Rithush").lastName("Vijiyarathan").email("hello@rithush.dev").phone("+41791234567").website("https://rithush.dev").build();
final NDefWifi wifi = new NDefWifiCreator().ssid("Guest").password("example-password").build();
final NDefWifi openWifi = new NDefWifiCreator().ssid("Open Guest").authentication(WifiAuthentication.OPEN).encryption(WifiEncryption.NONE).build();

final NDefMessage profile = new NDefMessageCreator().add(website).add(text).add(contact).build();
final NDefMessage network = new NDefMessageCreator().add(wifi).build();
```

| Content | Format | Defaults |
|---------|--------|----------|
| `NDefUri` | Absolute URI, including HTTPS, HTTP, `tel:` and `mailto:` | No default URI |
| `NDefText` | UTF-8 text with a language tag | Language `en` |
| `NDefContact` | vCard 4.0 | At least a first or last name is required |
| `NDefWifi` | Wi-Fi WSC credentials | WPA2-Personal with AES |

Creators collect values; `build()` creates an immutable object. Domain constructors
also validate their values. Wi-Fi credentials are stored as readable data on the tag.
Phone and application support determines what happens when the tag is scanned.

## Encoding without a reader

```java
import com.rvi.application.NDefEncoder;
import com.rvi.application.TlvDecoder;
import com.rvi.application.TlvEncoder;
import com.rvi.domain.NDefMessage;
import java.util.List;

final NDefEncoder encoder = new NDefEncoder();
final NDefMessage message = encoder.encodeURIs(List.of("https://rithush.dev", "https://github.com/Vijiyarathan-Rithush"));
final byte[] tagData = new TlvEncoder().encode(message);
final NDefMessage decoded = new TlvDecoder().decode(tagData);
```

`NDefMessage.data()` returns a defensive copy of the NDEF bytes, without the TLV
wrapper, terminator or page padding. `TlvEncoder` and `TlvDecoder` handle the wrapper.
The reader service applies this conversion automatically when accessing a card.
The convenience methods `encodeURI()` and `encodeURIs()` accept the same absolute
URIs as `NDefUriCreator`, including HTTP, HTTPS, `tel:` and `mailto:`.
Include the scheme: use `https://www.example.com`, not `www.example.com`.

## Read usable content

```java
// With an already connected service:
final var links = service.readURIs(); // immutable List<String>
final var values = service.readContents(); // immutable List<NDefContent>

// Without hardware, decode an existing NDefMessage:
final var contents = new com.rvi.application.NDefDecoder().decode(message);
```

`read()` still returns the original validated `NDefMessage`. Typed decoding
returns `NDefUri`, `NDefText`, `NDefContact` or `NDefWifi` in record order.
vCard decoding supports SocialCard's vCard 4.0 fields (structured first/last name,
email, text phone and website); other or repeated properties are rejected.
Wi-Fi decoding supports one open network or WPA2-Personal/AES credential.
This is not a general-purpose vCard or WSC parser.

## Wait for a card

`connect()` does not wait for insertion. Use `ReaderMonitor` with your own
`IReaderListener` to react when a card is placed on or removed from a reader.
This console example keeps monitoring until Enter is pressed:

```java
import com.rvi.application.IReaderListener;
import com.rvi.application.ReaderMonitor;
import com.rvi.service.ReaderService;
import javax.smartcardio.CardTerminal;
import javax.smartcardio.TerminalFactory;

public final class MonitorExample
{
    public static void main(final String[] args) throws Exception
    {
        final var names = ReaderService.listReaders();
        if (names.isEmpty())
        {
            System.out.println("Connect a PC/SC reader first.");
            return;
        }

        final String readerName = names.getFirst();
        final CardTerminal terminal =
                TerminalFactory.getDefault().terminals().getTerminal(readerName);
        if (terminal == null)
        {
            throw new IllegalStateException("Reader disconnected: " + readerName);
        }

        final IReaderListener listener = new IReaderListener()
        {
            @Override
            public void onCardInserted(final CardTerminal reader)
            {
                System.out.println("Card detected on " + reader.getName());
            }

            @Override
            public void onCardRemoved(final CardTerminal reader)
            {
                System.out.println("Card removed");
            }

            @Override
            public void onError(final Exception exception)
            {
                System.err.println(exception.getMessage());
            }
        };

        try (final ReaderMonitor monitor = new ReaderMonitor(terminal, listener))
        {
            monitor.start();
            System.out.println("Place a card on the reader. Press Enter to stop.");
            System.in.read();
        }
    }
}
```

Monitoring detects presence; it does not open a card connection. When writing,
use `ReaderService.create(readerName)` with the same reader name. The card can
be removed between detection and writing, so still handle write failures.

Callbacks run on the monitor's background thread. A polling or callback failure
is forwarded to `onError()` while active and ends monitoring. A monitor can
start only once; `close()` requests a stop, but an in-flight callback may finish.
Create a new monitor to restart.

## Use in a JavaFX application

Keep the GUI in a separate Maven project and add the dependency above. JavaFX
is supplied by your application; SocialCard has no JavaFX dependency.

- Populate the reader selector with `ReaderService.listReaders()` in a background task.
- Start a monitor for the selected reader and implement `IReaderListener`.
- Dispatch listener-driven UI updates with `Platform.runLater(...)`.
- Run connection, reading and writing in a JavaFX `Task` or background executor.
- Enable the write button only while a card is present and no write is running.
- Close the old monitor when switching readers and close the active monitor when
  the window closes. Each write can own its service in a try-with-resources block.

Your GUI manages input, status and application lifecycle. SocialCard handles
encoding, capacity checks, card communication and write verification.

## Errors and limitations

- `ReaderServiceException` reports connection and card communication failures.
- `CardCapacityException` reports messages that exceed the available card memory.
- `NDefValueException`, `NDefEncodingException`, `NDefMessageException` and
  `TlvException` report invalid values or unsupported message structures.
- On NTAG215, capacity comes from the capability
  container, which advertises 496 bytes on a factory-configured NTAG215.
- The supported NTAG215 layout starts with an NDEF TLV and ends with a terminator.
  Preceding control TLVs, chunked content and record IDs are not supported.
- Raw reads validate NDEF structure. Typed reads additionally validate the supported payload formats.
- NTAG215 writing requires a supported NDEF TLV layout, including the factory-formatted
  empty NTAG215. Replacing a longer message also clears the previously occupied
  pages through its terminator. Removing the card during a write can leave an empty
  message. A later SocialCard write uses the saved page count to finish clearing
  the affected area before committing the replacement.

## Troubleshooting

| Symptom | What to check |
|---------|---------------|
| Build fails with unsupported release 25 | Run `java -version` and `mvn -version`; both must use JDK 25 or later. Set your IDE project SDK too. |
| No reader found / empty reader list | Connect the USB reader, install its PC/SC driver and check the OS smart-card service (Windows Smart Card service; Linux pcscd). |
| No card present | Place a supported tag on the reader before `connect()`. The method does not wait. |
| Service is not connected | Call `connect()` inside the try-with-resources block before reading or writing. |
| Capacity exceeded | Reduce content. NTAG215 normally advertises 496 bytes. On Classic, inspect the MAD allocation and the NDEF TLV offset. |
| Invalid URI | Include a scheme such as `https://`; encode spaces as `%20`. |
| Unsupported card or layout | Check the driver-reported ATR and reader profile. On Classic, check the existing MAD1, access bits and NDEF TLV. Explicit initialization requires factory transport configuration and empty data blocks in every sector. |

Hardware access is exercised with test doubles in automated tests. The reported
ACR122U/NTAG215 setup is the project's reference hardware, not a compatibility
guarantee for other readers or tags. Run a real write/read test with your hardware.

## Build from source

```bash
git clone https://github.com/Vijiyarathan-Rithush/socialcard.git
cd socialcard
mvn clean verify
```

Use JDK 25. `com.rvi.Main` uses the reader `ACS ACR122 0` by default and writes the website and welcome text.

Use the ordinary **Main** configuration to replace NDEF on an already mapped card. For a factory-blank Classic 1K, explicitly call `initializeBlankClassic(message)` from Java code. The demo does not expose initialization or reader selection as command-line arguments. A normal `write(message)` or `writeURI(uri)` never initializes a Classic card.

The initializer checks all 16 sectors before the first update. It accepts factory transport permissions, the factory keys and data blocks filled with zeroes or FF. It allocates all 15 data sectors to NDEF, preserves block 0 and the factory Key B, publishes the directory last, and reads back the mapped data before reporting success. This configuration is intended for public NFC messages. Keep the card on the reader throughout. An interrupted initialization may leave a partially prepared card which the blank-card check will reject.

## License

[MIT](LICENSE) · [Rithush Vijiyarathan](https://github.com/Vijiyarathan-Rithush)
