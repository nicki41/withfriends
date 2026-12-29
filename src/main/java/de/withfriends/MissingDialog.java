package de.withfriends;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.entity.Player;

/**
 * Draws /missing as a dialog: advancements are buttons, missing parts are lines of text. Only loaded
 * by servers that have dialogs, 1.21.7 and newer. See {@link MissingMenu} for the others.
 */
final class MissingDialog implements MissingPage.View {
    private static final int WIDTH = 260;
    private static final ClickCallback.Options ONE_CLICK = ClickCallback.Options.builder()
            .uses(1).lifetime(Duration.ofHours(1)).build();

    @Override
    public int pageSize() {
        return 100;
    }

    @Override
    public void show(Player player, MissingPage page) {
        List<DialogBody> body = new ArrayList<>();
        body.add(text(page.about().lines()));
        List<Component> lines = page.entries().stream().filter(entry -> entry.onClick() == null).map(MissingDialog::line).toList();
        if (!lines.isEmpty()) {
            body.add(text(lines));
        }
        List<ActionButton> buttons = Stream.concat(page.entries().stream().filter(entry -> entry.onClick() != null),
                Stream.of(page.previous(), page.next(), page.back()).filter(Objects::nonNull)).map(MissingDialog::button).toList();
        ActionButton close = ActionButton.builder(page.close()).width(WIDTH).build();
        player.showDialog(Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(page.title()).body(body).build())
                .type(DialogType.multiAction(buttons, close, 1))));
    }

    private static Component line(MissingPage.Entry entry) {
        return Component.join(JoinConfiguration.separator(Component.text(" - ")),
                Stream.concat(Stream.of(entry.name()), entry.lines().stream()).toList());
    }

    private static ActionButton button(MissingPage.Entry entry) {
        return ActionButton.builder(entry.name()).width(WIDTH)
                .tooltip(entry.lines().isEmpty() ? null : Component.join(JoinConfiguration.newlines(), entry.lines()))
                .action(DialogAction.customClick((view, audience) -> entry.onClick().run(), ONE_CLICK))
                .build();
    }

    private static DialogBody text(List<Component> lines) {
        return DialogBody.plainMessage(Component.join(JoinConfiguration.newlines(), lines), WIDTH);
    }
}
