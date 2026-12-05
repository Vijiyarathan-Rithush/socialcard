# Classic NDEF and TLV coverage

This table covers the logical NFC data stream of an already mapped Classic 1K. The repository assembles that stream in MAD order, excluding trailers. Its transport, access checks and read-back verification are separate from the byte-level operations here. Each row has automated coverage in `ClassicTlvTest`. Physical-card confirmation is pending for all rows.

| Source | Requirement or policy | Method | Automated example |
| --- | --- | --- | --- |
| AN1304 §2.6, Table 9, §§2.6.1–4 | Walk ordered TLVs from the first mapped byte. Skip NULL padding and skip proprietary and reserved types using their lengths. Stop at FE or the mapped end. Select the first NDEF TLV. | `ClassicTlv.locate`, `read` | `preservesProprietaryAndReservedPrefixIncludingEmbeddedTypeBytes`, `skipsExtendedProprietaryValueAndIgnoresPaddingWithoutTerminator`, `readsFirstAndRefusesToHideLaterTlvs` |
| AN1304 §2.6, Fig. 5 | Short lengths cover 0 through 254. FF introduces a two-byte big-endian length from 255 through 65534. Each value must fit in the mapped region. | `ClassicTlv.locate` | `rejectsMalformedOrMissingTlvBeforeModification`, `updatesMessagesAcrossHeaderBlockAndSectorBoundaries` |
| AN1304 §§6.3, 6.4.1–2 | An empty mandatory TLV holds no message. A non-empty value uses the existing SocialCard message constructor and its supported record types. | `ClassicTlv.read`, `Slot.message` | `distinguishesEmptyFromInvalidNdef` |
| AN1304 §§5.1.4, 6.4.3 | Keep the start address. Reserve the new header width. Invalidate the length, write the payload, publish its length, then append FE if space remains. Merge changed bytes with the preflight block image. | `ClassicTlv.write`, `update` | `updatesMessagesAcrossHeaderBlockAndSectorBoundaries`, `stopsAtEveryFailedBlockIncludingFinalLengthAndTerminator` |
| AN1304 §6.4.3, Fig. 7 | If the message exactly fills the mapped region, omit FE. At offset zero with all 15 NFC sectors assigned, 715 NDEF bytes fit with FE and 716 fit without it. | `ClassicTlv.write` | `usesLastMappedByteWithOrWithoutTerminator`, `rejectsOversizeBeforeAnyBlockUpdate` |
| SocialCard write policy | Validate the full TLV stream and the existing first NDEF value before updating. Refuse a replacement when a later meaningful TLV would be overwritten or hidden by FE. A prefix is preserved byte for byte. | `ClassicTlv.locate`, `write` | `readsFirstAndRefusesToHideLaterTlvs`, `distinguishesEmptyFromInvalidNdef`, `preservesProprietaryAndReservedPrefixIncludingEmbeddedTypeBytes` |

Source: [NXP AN1304, NFC Type MIFARE Classic Tag Operation, rev. 1.3](https://www.nxp.com/docs/en/application-note/AN1304.pdf) ([copy used for verification](https://www.sol6.de/tech/Mifare_Classic_-_NDEF/AN1304.pdf)).

## What an interrupted update can leave

| Last acknowledged change | Possible observation on a subsequent read |
| --- | --- |
| None | The old message can still be present. A lost response can also hide a completed block write. |
| One-byte zero length | The first TLV declares an empty value. Old or partially updated payload bytes may make the remainder of the TLV stream malformed. |
| Payload blocks or extended-length suffix | The first length byte stays zero. Even a header crossing a block boundary cannot expose the intended positive length until the payload and remaining length bytes have been acknowledged. |
| Final length | The new message may be visible while the following TLV stream or terminator is still incomplete. |
| Final terminator, or final length on an exact fit | A separate read-back must succeed before the service reports success. |

An unacknowledged block has unknown physical contents. The simulation covers failures between acknowledged block writes and does not establish atomic writes on real silicon. A failed operation ends immediately. There is no implicit retry. Reconnect and inspect the card. A subsequent ordinary write can proceed only when its new preflight accepts the current layout.

Bytes after an existing terminator are outside the TLV stream. Growth can consume that space within the assigned sectors. Shrinking a message preserves remaining bytes beyond the new terminator, including stale payload. A shorter write does not erase these bytes for confidentiality. The Classic writer does not store the NTAG215 recovery marker.

A well-formed later TLV can be read past when selecting the first message, but an ordinary write refuses this layout, even if the replacement has the same length. This keeps subsequent application data intact and avoids hiding it behind a new terminator. A malformed later TLV invalidates the stream. SocialCard's existing NDEF domain rules also bound which old and new messages can be used here.
