package com.rvi.domain;

/**
 * Authentication modes supported by SocialCard Wi-Fi records.
 *
 * Pair {@link #OPEN} with {@link com.rvi.domain.WifiEncryption#NONE} and {@link #WPA2_PERSONAL} with {@link com.rvi.domain.WifiEncryption#AES}.
 */
public enum WifiAuthentication
{
    /** A network without authentication. */
    OPEN,
    /** WPA2-Personal authentication with a passphrase or key. */
    WPA2_PERSONAL
}
