package de.withfriends;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

class ChatMentionsTest {
    private final ChatMentions mentions = new ChatMentions(
            name -> name.equalsIgnoreCase("Nick") ? "Nick" : name.equalsIgnoreCase(".Bedrock") ? ".Bedrock" : null,
            name -> Component.text("[" + name + "]"));

    @Test
    void highlightsOnlinePlayersOnly() {
        assertEquals("hi [Nick], where is @Nobody?", highlight("hi @nick, where is @Nobody?"));
        assertEquals(Set.of("Nick"), mentions.mentioned());
    }

    @Test
    void leavesMailAddressesAndLongerNamesAlone() {
        assertEquals("me@nick.de @nickname nick", highlight("me@nick.de @nickname nick"));
        assertEquals(Set.of(), mentions.mentioned());
    }

    @Test
    void findsNamesWithADot() {
        assertEquals("[.Bedrock] and [Nick].", highlight("@.Bedrock and @Nick."));
    }

    private String highlight(String message) {
        return PlainTextComponentSerializer.plainText().serialize(mentions.highlight(Component.text(message)));
    }
}
