package taskmgr.cli;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The parser alone: what is refused before anything is opened. */
class CommandLineTest extends CliTestBase {

    @Test
    void anUnknownCommandIsAUsageError() {
        assertEquals(1, run("frobnicate"));
        assertTrue(err().contains("unknown command 'frobnicate' — `help` lists the commands"), err());
        assertTrue(Files.notExists(data()));
    }

    @Test
    void aGroupNamesItsCommands() {
        assertEquals(1, run("project"));
        assertTrue(err().contains("`project` takes add, list, rename or rm — `help project` explains them"), err());
        assertEquals(1, run("tag", "frob"));
        assertTrue(err().contains("unknown command 'tag frob' — `tag` takes add, list, rename or rm"), err());
    }

    @Test
    void anUnknownOrMisusedOptionIsAUsageError() {
        assertEquals(1, run("list", "--bogus"));
        assertTrue(err().contains("unknown option '--bogus' — `list` takes --project, --no-project, --status"), err());
        assertEquals(1, run("add", "x", "--status"));
        assertTrue(err().contains("option -s, --status needs a value: -s, --status STATUS"), err());
        assertEquals(1, run("list", "--json=x"));
        assertTrue(err().contains("option --json takes no value"), err());
        // a value may hang on a short option, with an equals sign or without
        assertEquals("stormfix", CommandLine.parse(new String[] {"list", "-q=stormfix"}).options().value("query"));
        assertEquals("stormfix", CommandLine.parse(new String[] {"list", "-qstormfix"}).options().value("query"));
        assertEquals("=quoted", CommandLine.parse(new String[] {"list", "--query==quoted"}).options().value("query"));
        assertEquals("=quoted", CommandLine.parse(new String[] {"list", "-q", "=quoted"}).options().value("query"));
        assertEquals(1, run("rm", "7", "-yx"));
        assertTrue(err().contains("option -yx takes no value — short options are written one by one"), err());
        assertEquals(1, run("add", "x", "-s", "open", "--status", "wip"));
        assertTrue(err().contains("option --status is given twice"), err());
        assertEquals(1, run("list", "-x"));
        assertTrue(err().contains("unknown option '-x' — `list` takes"), err());
        assertEquals(1, run("--bogus", "list"));
        assertTrue(err().contains("the global options are --data, --json, --pretty, --help, --version"), err());
        assertEquals(1, run("--data", "another", "list"));
        assertTrue(err().contains("option --data is given twice"), err());
    }

    @Test
    void theOperandsAreCounted() {
        assertEquals(1, run("add"));
        assertTrue(err().contains("`add` takes TITLE — got 0. For example: add \"Fix the build\""), err());
        assertEquals(1, run("add", "a", "b", "c"));
        assertTrue(err().contains("`add` takes TITLE — got 3. For example: "), err());
        assertEquals(1, run("list", "x"));
        assertTrue(err().contains("`list` takes no operands — got 1"), err());
        assertEquals(1, run("edit"));
        assertTrue(err().contains("`edit` takes ID… — got 0"), err());
        assertEquals(1, run("edit", "--title", "x"));
        assertTrue(err().contains("`edit` takes ID… — got 0"), err());
        // an array on --input names its tasks itself, and several ids are one command
        assertEquals(List.of(), CommandLine.parse(new String[] {"edit", "--input", "-"}).options().operands());
        assertEquals(List.of("7", "8"),
                CommandLine.parse(new String[] {"edit", "7", "8", "-P", "2"}).options().operands());
        assertEquals(1, run("project", "rename", "a"));
        assertTrue(err().contains("`project rename` takes ID|NAME NEW-NAME — got 1"), err());
        assertEquals(1, run("help", "a", "b", "c"));
        assertTrue(Files.notExists(data()));
    }

    @Test
    void contradictingOptionsAreRefused() {
        assertEquals(1, run("edit", "7", "--due", "today", "--no-due"));
        assertTrue(err().contains("give either --due or --no-due, not both"), err());
        assertEquals(1, run("edit", "7", "-p", "Engine", "--no-project"));
        assertTrue(err().contains("give either --project or --no-project, not both"), err());
        assertEquals(1, run("list", "--status", "open", "--open"));
        assertTrue(err().contains("give either --status or --open, not both"), err());
        assertEquals(1, run("list", "--project", "Engine", "--no-project"));
    }

    @Test
    void aDestructiveCommandNeedsYes() {
        final List<String[]> destructive = List.of(
                new String[] {"rm", "7"},
                new String[] {"project", "rm", "Engine"},
                new String[] {"tag", "rm", "bug"});
        for (final String[] command : destructive) {
            assertEquals(1, run(command), String.join(" ", command));
            assertTrue(err().contains("deletes without a way back — pass --yes (or -y) to confirm"), err());
        }
        assertTrue(Files.notExists(data()));
    }

    @Test
    void everyFormOfAnOptionIsRead() {
        final Options longForm = CommandLine.parse(
                new String[] {"add", "T", "--project=Engine", "-P1", "-t", "a,b", "--tag", "c"}).options();

        assertEquals("Engine", longForm.value("project"));
        assertEquals("1", longForm.value("priority"));
        assertEquals(List.of("a,b", "c"), longForm.values("tag"));
        assertEquals(List.of("T"), longForm.operands());

        final Options attached = CommandLine.parse(new String[] {"add", "-pEngine", "-sWIP", "--", "--not-an-option"})
                .options();

        assertEquals("Engine", attached.value("project"));
        assertEquals("WIP", attached.value("status"));
        assertEquals(List.of("--not-an-option"), attached.operands());
    }

    @Test
    void theGlobalOptionsStandAnywhere() {
        final CommandLine.Parsed early = CommandLine.parse(new String[] {"--json", "list", "--pretty", "--data", "x", "--open"});
        assertTrue(early.globals().json());
        assertTrue(early.globals().pretty());
        assertEquals("x", early.globals().data());
        assertEquals(Command.LIST, early.command());
        assertTrue(early.options().isSet("open"));

        final CommandLine.Parsed late = CommandLine.parse(new String[] {"add", "T", "-p", "Engine", "--json"});
        assertTrue(late.globals().json());
        assertFalse(late.globals().pretty());
        assertEquals(Command.ADD, late.command());
        assertEquals("Engine", late.options().value("project"));
    }

    @Test
    void helpAndVersionAreSeenBeforeTheCommandRuns() {
        final CommandLine.Parsed help = CommandLine.parse(new String[] {"add", "--help"});
        assertTrue(help.help());
        assertEquals("add", help.topic());
        assertNull(help.command());

        assertEquals("project", CommandLine.parse(new String[] {"project", "--help"}).topic());
        assertNull(CommandLine.parse(new String[] {"--help"}).topic());
        assertTrue(CommandLine.parse(new String[] {"list", "-V"}).version());
        assertEquals("project", CommandLine.parse(new String[] {"project", "-h"}).topic());
    }

    @Test
    void theAliasesResolveToTheirCommands() {
        assertEquals(Command.LIST, CommandLine.parse(new String[] {"ls"}).command());
        assertEquals(Command.ADD, CommandLine.parse(new String[] {"new", "T"}).command());
        assertEquals(Command.EDIT, CommandLine.parse(new String[] {"update", "7", "--title", "x"}).command());
        assertEquals(Command.RM, CommandLine.parse(new String[] {"delete", "7", "-y"}).command());
        assertEquals(Command.PROJECT_LIST, CommandLine.parse(new String[] {"projects"}).command());
        assertEquals(Command.TAG_LIST, CommandLine.parse(new String[] {"tags"}).command());
        assertEquals(Command.PROJECT_ADD, CommandLine.parse(new String[] {"project", "create", "Engine"}).command());
        assertEquals(Command.PROJECT_RENAME, CommandLine.parse(new String[] {"project", "edit", "a", "b"}).command());
        assertEquals(Command.TAG_RM, CommandLine.parse(new String[] {"tag", "remove", "bug", "-y"}).command());
    }

    @Test
    void theEnvelopeNameIsGuessedWithoutValidatingTheLine() {
        assertEquals("project add", CommandLine.commandWord(new String[] {"--json", "project", "add", "Engine"}));
        assertEquals("list", CommandLine.commandWord(new String[] {"--data", "x", "ls"}));
        assertEquals("tag rm", CommandLine.commandWord(new String[] {"tag", "rm", "bug"}));
        assertEquals("tag list", CommandLine.commandWord(new String[] {"tags"}));
        assertNull(CommandLine.commandWord(new String[] {"frobnicate", "--json"}));
        assertNull(CommandLine.commandWord(new String[] {"--data", "x"}));
    }

    @Test
    void aValueThatIsNotAnIdIsAValidationError() {
        final CliTestBase.Answer answer = json("show", "abc");

        assertEquals(1, answer.status());
        assertEquals(Boolean.FALSE, answer.document().get("ok"));
        assertEquals("show", answer.document().get("command"));
        assertEquals("VALIDATION", answer.error().get("code"));
        assertEquals("task id 'abc' — expected a whole number as `list` prints it", answer.error().get("message"));
        assertEquals("task-manager: task id 'abc' — expected a whole number as `list` prints it", err().strip());
    }
}
