package com.rvi;

import com.rvi.application.NDefDecoder;
import com.rvi.domain.NDefText;
import com.rvi.domain.NDefUri;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MainTest
{
    @Test
    void demoMessageContainsWebsiteThenWelcomeText()
    {
        assertEquals(
                List.of(new NDefUri("https://rithush.dev"), new NDefText("Welcome to my SocialCard", "en")),
                new NDefDecoder().decode(Main.createMessage()));
    }
}
