package com.javalens.ui.common.platform;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.javalens.ui.common.platform.Command.Menu.FILE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandsTest {
    private final ContextKeys context = new ContextKeys();
    private final Commands commands = new Commands(context);
    private final List<String> ran = new ArrayList<>();

    private Command command(String id) {
        return Command.of(id, "Do " + id, () -> ran.add(id));
    }

    @Test
    void aMenuIsInSectionsHoweverTheCommandsWereAdded() {
        commands.add(command("exit").in(FILE, 9, 1), command("folder").in(FILE, 1, 2), command("open").in(FILE, 1, 1), command("hidden"));
        assertThat(commands.menu(FILE)).extracting(s -> s.stream().map(Command::id).toList())
                .containsExactly(List.of("open", "folder"), List.of("exit"));
        assertThat(commands.menu(Command.Menu.HELP)).isEmpty();
    }

    @Test
    void aMissingContextStopsTheCommandAndSaysWhy() {
        List<String> said = new ArrayList<>();
        commands.setOnBlocked((c, reason) -> said.add(c.id() + ": " + reason));
        commands.add(command("close").needs(ContextKey.ARCHIVE_OPEN));

        assertThat(commands.run("close")).isFalse();
        assertThat(said).containsExactly("close: Open an archive first");

        context.set(ContextKey.ARCHIVE_OPEN, true);
        assertThat(commands.run("close")).isTrue();
        assertThat(ran).containsExactly("close");
    }

    @Test
    void aCommandCanHaveItsOwnReason() {
        String[] reason = {"Only for JARs"};
        commands.add(command("x").blockedWhen(() -> reason[0]));
        assertThat(commands.unavailable(commands.get("x"))).isEqualTo("Only for JARs");
        reason[0] = null;
        assertThat(commands.run("x")).isTrue();
    }

    @Test
    void anIdIsUsedOnce() {
        commands.add(command("a"));
        assertThatThrownBy(() -> commands.add(command("a"))).hasMessageContaining("Two commands are called a");
        assertThatThrownBy(() -> commands.run("b")).hasMessageContaining("No command is called b");
    }

    @Test
    void listenersHearOnlyRealChanges() {
        int[] told = {0};
        context.onChange(() -> told[0]++);
        context.set(ContextKey.FILE_OPEN, true);
        context.set(ContextKey.FILE_OPEN, true);
        context.set(ContextKey.CLASS_OPEN, false);
        assertThat(told[0]).isEqualTo(1);
    }
}
