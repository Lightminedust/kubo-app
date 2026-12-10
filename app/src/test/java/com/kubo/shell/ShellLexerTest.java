package com.kubo.shell;

import com.kubo.shell.ShellLexer.Kind;
import com.kubo.shell.ShellLexer.Token;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShellLexerTest {

    /** The kind of the token that starts at the first place the piece is found. */
    private static Kind kindOf(String text, String piece) {
        return kindOf(text, piece, 0);
    }

    private static Kind kindOf(String text, String piece, int from) {
        int at = text.indexOf(piece, from);
        for (Token token : ShellLexer.lex(text)) {
            if (token.start() == at) {
                return token.kind();
            }
        }
        return null;
    }

    @Test
    void theFirstLineSaysWhichShellAndCommentsStayComments() {
        String text = "#!/bin/bash\n# clean up\necho hi # done\n";
        assertEquals(Kind.SHEBANG, kindOf(text, "#!/bin/bash"));
        assertEquals(Kind.COMMENT, kindOf(text, "# clean up"));
        assertEquals(Kind.COMMENT, kindOf(text, "# done"));
    }

    @Test
    void theFirstWordOfEachCommandIsTheCommand() {
        String text = "rm -rf /tmp/x && systemctl restart nginx | tee out; ls";
        assertEquals(Kind.COMMAND, kindOf(text, "rm"));
        assertEquals(Kind.OPTION, kindOf(text, "-rf"));
        assertEquals(Kind.PATH, kindOf(text, "/tmp/x"));
        assertEquals(Kind.OPERATOR, kindOf(text, "&&"));
        assertEquals(Kind.COMMAND, kindOf(text, "systemctl"));
        assertEquals(Kind.WORD, kindOf(text, "restart"));
        assertEquals(Kind.COMMAND, kindOf(text, "tee"));
        assertEquals(Kind.COMMAND, kindOf(text, "ls"));
    }

    @Test
    void sudoAndTheLikeLeaveTheCommandAfterThem() {
        String text = "sudo -u www-data nohup php artisan queue:work";
        assertEquals(Kind.COMMAND, kindOf(text, "sudo"));
        assertEquals(Kind.COMMAND, kindOf(text, "nohup"));
        assertEquals(Kind.COMMAND, kindOf(text, "php"));
    }

    @Test
    void keywordsOpenTheWayToACommand() {
        String text = "if [ -f /etc/x ]; then\n  cat /etc/x\nfi\nfor f in *.log; do gzip \"$f\"; done\n";
        assertEquals(Kind.KEYWORD, kindOf(text, "if"));
        assertEquals(Kind.COMMAND, kindOf(text, "["));
        assertEquals(Kind.KEYWORD, kindOf(text, "then"));
        assertEquals(Kind.COMMAND, kindOf(text, "cat"));
        assertEquals(Kind.KEYWORD, kindOf(text, "fi"));
        assertEquals(Kind.KEYWORD, kindOf(text, "for"));
        assertEquals(Kind.VARIABLE, kindOf(text, "f in"));
        assertEquals(Kind.KEYWORD, kindOf(text, "in"));
        assertEquals(Kind.KEYWORD, kindOf(text, "do"));
        assertEquals(Kind.COMMAND, kindOf(text, "gzip"));
        assertEquals(Kind.KEYWORD, kindOf(text, "done"));
    }

    @Test
    void stringsKeepTheirVariablesApart() {
        String text = "echo \"hello $USER, in ${HOME}\" 'not $this'";
        List<Token> tokens = ShellLexer.lex(text);
        assertEquals(Kind.STRING, kindOf(text, "\"hello"));
        assertEquals(Kind.VARIABLE, kindOf(text, "$USER"));
        assertEquals(Kind.VARIABLE, kindOf(text, "${HOME}"));
        assertEquals(Kind.STRING, kindOf(text, "'not $this'"));
        Token user = tokens.stream().filter(token -> token.text(text).equals("$USER")).findFirst().orElseThrow();
        assertTrue(user.quoted());
        assertTrue(tokens.stream().noneMatch(token -> token.text(text).equals("$this")));
    }

    @Test
    void substitutionsAreReadAsCommandsOfTheirOwn() {
        String text = "NOW=$(date +%F)\nfiles=`ls /srv`\n";
        assertEquals(Kind.ASSIGN, kindOf(text, "NOW="));
        assertEquals(Kind.SUBSTITUTION, kindOf(text, "$("));
        assertEquals(Kind.COMMAND, kindOf(text, "date"));
        assertEquals(Kind.SUBSTITUTION, kindOf(text, ")"));
        assertEquals(Kind.SUBSTITUTION, kindOf(text, "`"));
        assertEquals(Kind.COMMAND, kindOf(text, "ls"));
        assertEquals(Kind.PATH, kindOf(text, "/srv"));
    }

    @Test
    void redirectionsLeadToTheirFile() {
        String text = "backup >> /var/log/backup.log 2>&1\ncat < input.txt > out\n";
        assertEquals(Kind.REDIRECT, kindOf(text, ">>"));
        assertEquals(Kind.PATH, kindOf(text, "/var/log/backup.log"));
        assertEquals(Kind.REDIRECT, kindOf(text, "2>&1"));
        assertEquals(Kind.REDIRECT, kindOf(text, "<"));
        assertEquals(Kind.PATH, kindOf(text, "input.txt"));
        assertEquals(Kind.PATH, kindOf(text, "out"));
    }

    @Test
    void aHereDocumentIsTextUpToItsEndLine() {
        String text = "cat > /etc/motd <<'EOF'\nrm -rf / is not run\n$HOME stays text\nEOF\necho after\n";
        assertEquals(Kind.HEREDOC, kindOf(text, "rm -rf"));
        assertEquals(Kind.COMMAND, kindOf(text, "echo after"));
        assertTrue(ShellLexer.lex(text).stream().noneMatch(token -> token.kind() == Kind.VARIABLE));
    }

    @Test
    void casePatternsAreNotCommands() {
        String text = "case \"$1\" in\n  start) run ;;\n  stop|halt) halt_it ;;\nesac\n";
        assertEquals(Kind.KEYWORD, kindOf(text, "case"));
        assertEquals(Kind.KEYWORD, kindOf(text, "in"));
        assertEquals(Kind.WORD, kindOf(text, "start"));
        assertEquals(Kind.COMMAND, kindOf(text, "run"));
        assertEquals(Kind.WORD, kindOf(text, "stop"));
        assertEquals(Kind.COMMAND, kindOf(text, "halt_it"));
        assertEquals(Kind.KEYWORD, kindOf(text, "esac"));
    }

    @Test
    void halfWrittenTextNeverFails() {
        for (String text : List.of("echo \"open", "x=$(", "if [ ", "cat <<EOF\nnever ends", "${", "'", "`", "2>",
                "case x in", "a=\\", "$((1+")) {
            List<Token> tokens = ShellLexer.lex(text);
            for (Token token : tokens) {
                assertTrue(token.start() >= 0 && token.end() <= text.length() && token.start() < token.end(), text);
            }
        }
    }

    @Test
    void tokensFollowEachOtherWithoutOverlap() {
        String text = "#!/bin/sh\nset -eu\nDIR=\"${1:-/srv}\"\nfind \"$DIR\" -name '*.tmp' -mtime +7 -delete\n"
                + "[ -d \"$DIR\" ] || exit 1\necho $((2 * 3)) >&2\n";
        int last = 0;
        for (Token token : ShellLexer.lex(text)) {
            assertTrue(token.start() >= last, token + " in " + text);
            last = token.end();
        }
    }
}
