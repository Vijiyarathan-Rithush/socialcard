package com.rvi.domain;

/**
 * A typed value that can be encoded as an NDEF record.
 *
 * The permitted implementations represent URI, text, contact and Wi-Fi content. Combine values with {@link com.rvi.application.creator.NDefMessageCreator}.
 */
public sealed interface NDefContent permits NDefUri, NDefText, NDefContact, NDefWifi
{
}
