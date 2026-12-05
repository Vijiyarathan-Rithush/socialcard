# MIFARE Classic 1K directory and permissions

A Classic 1K card has sixteen sectors. Each sector has three data blocks and a trailer, and every block holds sixteen bytes. Sector zero contains the manufacturer block, the two MAD1 blocks and its trailer. SocialCard builds a logical address space from the adjacent sectors that the directory assigns to NDEF. A card that assigns only sectors 4 and 5 supplies 96 bytes. Its logical blocks 0–5 are physical blocks 16, 17, 18, 20, 21 and 22. A gap between two NFC allocations stops the operation.

## Implementation coverage

All methods below belong to `com.rvi.application.ClassicLayout`. The test methods belong to `ClassicLayoutTest`. Each row was verified with simulated bytes under JDK 25. Physical reader and card verification remains open.

| Source | Requirement and supported scope | Method | Automated evidence |
| --- | --- | --- | --- |
| AN10787 §§2.1–2.4, 3.2, 3.4, 3.8 | Read block 1 then block 2, validate the publisher pointer range, require DA and MAD1, decode AIDs low byte first. Accept both mono-application and multi-application directories. Reserved GPB/info bits must be zero in this profile. A foreign application contradicts a mono-application NFC allocation. | `parse` | `rejectsMalformedDirectoryOrUnreachableAllocation`, `rejectsUnavailableDirectoryUnsupportedVersionAndReservedFlags`, `acceptsMonoAndMultiDirectoryProfilesAndIgnoresManufacturerBlockCondition` |
| AN10787 §3.7, Table 11 | Verify the stored CRC over the info byte and all fifteen AIDs in physical byte order. | `crc`, `parse` | `reproducesBothBlocksOfNxpTable11AndTheIndependentCheckString`, `rejectsMalformedDirectoryOrUnreachableAllocation` |
| AN1304 §6.1, §6.4.1 step 3 | Select only the contiguous NFC AID allocation. Skip trailers for every logical block and enforce both allocation boundaries. | `parse`, `block` | `mapsEveryContiguousAllocationSkippingAllTrailers` covers every possible contiguous range, including one sector and all fifteen. |
| MF1S50YYX_V1 §8.7.1, Fig. 10 and Tables 7–8 | Decode three condition bits per group and verify all twelve complement bits. Use public Key A only. | `Access.decode`, `Access.matches` | `rejectsEverySingleBitCorruptionInEitherAccessCopy`, `checksEveryDataAndTrailerConditionInItsOwnGroupAgainstTheStandardProfiles` |
| AN1304 §2.5.1, Tables 4–5 | Accept standard MAD data/trailer profiles. Check the block-zero condition for redundancy. The physical manufacturer block is outside the data map. | `parse` | `acceptsMonoAndMultiDirectoryProfilesAndIgnoresManufacturerBlockCondition` |
| AN1304 §2.5.2, Tables 7–8, §§6.1–6.1.1, Table 12 | Accept mapping major 1 with minor 0–3, public read, and either public write or read-only. Cross-check each GPB against the three data groups and the trailer group. | `validateTrailer` | `testsAllGpbVersionsAndAccessCombinations`, `checksEveryDataAndTrailerConditionInItsOwnGroupAgainstTheStandardProfiles` |
| AN1304 §6.4.1, AN1305 §2.1 | The simple NFC configuration is supported. Proprietary sectors or vendor access rules within the NFC allocation cause a controlled refusal. Foreign sectors outside it are never mapped. | `parse`, `validateTrailer` | `mapsEveryContiguousAllocationSkippingAllTrailers`, `testsAllGpbVersionsAndAccessCombinations` |

### CRC in register order and memory order

AN10787 names the preset `E3` in its discussion of the reader coprocessor. For the direct MSB-first recurrence, the initial state is `C7` (the eight bits of `E3` in reverse order), the feedback polynomial is `1D`, and the final XOR is zero. Table 11 prints each block with byte 15 on the left. Reading both rows from byte 0 upwards and excluding the stored CRC gives this test input.

```text
Block 1, bytes 1–15    01 01 08 01 08 01 08 00 00 00 00 00 00 04 00
Block 2, bytes 0–15    03 10 03 10 02 10 02 10 00 00 00 00 00 00 11 30
```

The direct algorithm returns `89`, matching byte zero of block 1. Substituting `E3` as the direct seed gives `A2`. For ASCII `123456789` the direct algorithm returns `99`. These checks establish the software representation. The document does not specify the internal wiring of every reader. [NXP AN10787 rev. 7.5, §3.7](https://www.nxp.com/docs/en/application-note/AN10787.pdf) · [CRC-8/MIFARE-MAD catalogue entry](https://reveng.sourceforge.io/crc-catalogue/1-15.htm#crc.cat.crc-8-mifare-mad)

### Physical permissions and the supported profile

The table gives ordinary physical read and write permissions for **data blocks**. A and B denote successful authentication with the sector's corresponding key.

| C1 C2 C3 | Read block | Write block |
| --- | --- | --- |
| 000 | A or B | A or B |
| 001 | A or B | Never |
| 010 | A or B | Never |
| 011 | B | B |
| 100 | A or B | B |
| 101 | B | Never |
| 110 | A or B | B |
| 111 | Never | Never |

NDEF read/write uses `000` for all three NFC data blocks and `011` for their trailer. This restricts changes to keys, access bits and GPB to the issuer's Key B. The read-only profile uses `010` for the data and `110` for the trailer, which disables writes to the keys and permissions. The MAD issuer-write profile uses `100` for both directory blocks and `011` for the trailer. Both accepted trailer profiles allow Key A to read the access bits and GPB. Key A itself is never readable. A readable Key B in other trailer profiles cannot authorize subsequent memory access. SocialCard authenticates only with the public Key A for the relevant application. It does not read administrative keys or use value-block operations. [MIFARE Classic EV1 1K rev. 3.2, §§8.7.1–8.7.3](https://www.nxp.com/docs/en/data-sheet/MF1S50YYX_V1.pdf) · [NXP AN1304 rev. 1.3, §§2.5.1–2.5.2](https://www.sol6.de/tech/Mifare_Classic_-_NDEF/AN1304.pdf)

A full fifteen-sector allocation provides 720 TLV bytes. Pre-existing allocations, a TLV header, a terminator when present, and any preceding TLVs determine the usable message length. MAD2, MAD3, proprietary access schemes, administrative changes and sector formatting are outside this layout implementation. [NXP AN1305 rev. 1.3](https://www.nxp.com/docs/en/application-note/AN1305.pdf)
