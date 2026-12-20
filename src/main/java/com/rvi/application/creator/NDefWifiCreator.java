package com.rvi.application.creator;

import com.rvi.domain.NDefWifi;
import com.rvi.domain.WifiAuthentication;
import com.rvi.domain.WifiEncryption;

/**
 * Builds an immutable {@link com.rvi.domain.NDefWifi}.
 *
 * The defaults are WPA2-Personal and AES. An open network needs OPEN authentication, NONE encryption and no password. A written tag exposes its credentials to readers.
 *
 * <p>Example with the corresponding types imported
 * <pre>{@code
 * final NDefWifi guest = new NDefWifiCreator().ssid("Guest")
 *         .authentication(WifiAuthentication.OPEN)
 *         .encryption(WifiEncryption.NONE).build();
 * }</pre>
 */
public final class NDefWifiCreator
{
    private String ssid;
    private WifiAuthentication authentication = WifiAuthentication.WPA2_PERSONAL;
    private WifiEncryption encryption = WifiEncryption.AES;
    private String password;

    /** Starts a credential with WPA2-Personal authentication and AES encryption. */
    public NDefWifiCreator()
    {
    }

    /**
     * Sets the network name, limited to 32 UTF-8 bytes.
     *
     * @param ssid the network name in UTF-8
     * @return this builder
     */
    public NDefWifiCreator ssid(final String ssid)
    {
        this.ssid = ssid;
        return this;
    }

    /**
     * Sets the authentication mode. The default is WPA2_PERSONAL.
     *
     * @param authentication the Wi-Fi authentication mode
     * @return this builder
     */
    public NDefWifiCreator authentication(final WifiAuthentication authentication)
    {
        this.authentication = authentication;
        return this;
    }

    /**
     * Sets the encryption mode. The default is AES.
     *
     * @param encryption the Wi-Fi encryption mode
     * @return this builder
     */
    public NDefWifiCreator encryption(final WifiEncryption encryption)
    {
        this.encryption = encryption;
        return this;
    }

    /**
     * Sets the WPA2 passphrase or hexadecimal key. Open networks require no password.
     *
     * @param password the Wi-Fi password or hexadecimal key
     * @return this builder
     */
    public NDefWifiCreator password(final String password)
    {
        this.password = password;
        return this;
    }

    /**
     * Validates the collected values and creates an immutable result without accessing hardware.
     *
     * @return the validated value
     * @throws com.rvi.domain.exception.NDefValueException if the collected fields are invalid
     */
    public NDefWifi build()
    {
        return new NDefWifi(ssid, authentication, encryption, password);
    }
}
