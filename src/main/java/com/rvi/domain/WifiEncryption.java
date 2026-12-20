package com.rvi.domain;

/**
 * Encryption modes supported by SocialCard Wi-Fi records.
 *
 * Use {@link #NONE} for an open network or {@link #AES} for WPA2-Personal.
 */
public enum WifiEncryption
{
    /** No encryption, for an open network. */
    NONE,
    /** AES encryption for WPA2-Personal. */
    AES
}
