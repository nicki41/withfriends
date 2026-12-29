package de.withfriends;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;

/**
 * Finds the {@code @name}s in one chat message.
 */
final class ChatMentions {
    // Not inside of a word, so that mail addresses are left alone. Names of Bedrock players can
    // start with a dot.
    private static final Pattern MENTION = Pattern.compile("(?<![\\w@.])@(\\.?\\w{1,20})");

    private final Function<String, String> findPlayer;
    private final Function<String, Component> format;
    private final Set<String> mentioned = new LinkedHashSet<>();

    /**
     * @param findPlayer returns the exact name of an online player, or null if there is none
     * @param format     what to show for the name
     */
    ChatMentions(Function<String, String> findPlayer, Function<String, Component> format) {
        this.findPlayer = findPlayer;
        this.format = format;
    }

    /** Returns the message with every mention of an online player replaced by its formatted name. */
    Component highlight(Component message) {
        return message.replaceText(TextReplacementConfig.builder().match(MENTION).replacement((match, original) -> {
            String name = findPlayer.apply(match.group(1));
            if (name == null) {
                return original;
            }
            mentioned.add(name);
            return format.apply(name);
        }).build());
    }

    /** The players found by {@link #highlight}. */
    Set<String> mentioned() {
        return mentioned;
    }
}
