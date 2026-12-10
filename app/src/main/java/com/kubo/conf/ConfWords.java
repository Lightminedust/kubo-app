package com.kubo.conf;

import com.kubo.shell.ShellCompletion;
import com.kubo.shell.ShellCompletion.Item;
import com.kubo.shell.ShellCompletion.ItemKind;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The words of each kind of file, with a few words on each: what can be typed at the start of a line, the values a
 * key takes, the sections. The completion box proposes them; the reading knows a key written in the wrong case.
 */
public final class ConfWords {

    private ConfWords() {
    }

    /** A word: its name, a hint in English for {@code t()}, the section it belongs to for files of sections. */
    public record Word(String name, String hint, String section) {
    }

    private static final Map<ConfKind, Map<String, Word>> WORDS = new EnumMap<>(ConfKind.class);
    private static final Map<ConfKind, Map<String, List<String>>> VALUES = new EnumMap<>(ConfKind.class);
    private static final Map<ConfKind, List<String>> SECTIONS = new EnumMap<>(ConfKind.class);

    static {
        words(ConfKind.NGINX, "", """
                listen|port listened on
                server_name|names answered
                root|folder served
                alias|folder served for this location
                index|first files tried
                try_files|files tried in order
                location|block for some paths
                server|a site
                upstream|group of back ends
                proxy_pass|forward to
                proxy_set_header|header sent to the back end
                proxy_http_version|HTTP version to the back end
                proxy_read_timeout|wait for the back end
                proxy_connect_timeout|wait to connect
                proxy_send_timeout|wait to send
                proxy_buffering|keep answers in memory
                proxy_redirect|rewrite redirects from the back end
                proxy_cache|cache zone
                proxy_cache_path|cache folder and zone
                proxy_cache_valid|cache time per status
                proxy_next_upstream|when to try the next back end
                fastcgi_pass|forward to PHP
                fastcgi_param|value sent to PHP
                uwsgi_pass|forward to uWSGI
                grpc_pass|forward to gRPC
                include|read another file here
                return|answer at once
                rewrite|change the address
                add_header|header added to answers
                ssl_certificate|certificate
                ssl_certificate_key|certificate key
                ssl_protocols|TLS versions allowed
                ssl_ciphers|ciphers allowed
                ssl_prefer_server_ciphers|server chooses the cipher
                ssl_session_cache|TLS session cache
                ssl_session_timeout|TLS session lifetime
                ssl_session_tickets|TLS session tickets
                ssl_stapling|send the certificate status
                ssl_dhparam|Diffie-Hellman parameters
                ssl_trusted_certificate|chain to check the status
                http2|HTTP/2
                access_log|log of requests
                error_log|log of errors
                log_format|log line format
                client_max_body_size|largest upload
                client_body_timeout|wait for the upload
                keepalive_timeout|keep connections open
                send_timeout|wait between two writes
                gzip|compress answers
                gzip_types|types compressed
                gzip_min_length|smallest answer compressed
                limit_req|request limit
                limit_req_zone|request limit zone
                limit_conn|connection limit
                limit_conn_zone|connection limit zone
                allow|let in
                deny|refuse
                satisfy|any or all checks
                auth_basic|ask a password
                auth_basic_user_file|password file
                autoindex|list folders
                charset|text encoding
                error_page|page for an error
                expires|browser cache time
                if|condition
                set|set a variable
                map|value from another value
                default_type|type when unknown
                types|types by extension
                sendfile|send files from the kernel
                tcp_nopush|send headers with the file
                tcp_nodelay|send at once
                server_tokens|show the nginx version
                worker_processes|workers
                worker_connections|connections per worker
                events|connection settings
                http|web settings
                stream|TCP and UDP forwarding
                resolver|DNS servers
                real_ip_header|header with the visitor address
                set_real_ip_from|trusted proxy
                internal|only from nginx itself
                keepalive|idle connections kept
                ip_hash|same back end per visitor
                least_conn|back end with fewest connections
                """);
        valuesOf(ConfKind.NGINX, """
                proxy_http_version|1.1
                ssl_protocols|TLSv1.2 TLSv1.3
                return|301 https://$host$request_uri|302|403|404|444
                satisfy|any|all
                autoindex|on|off
                gzip|on|off
                sendfile|on|off
                server_tokens|off|on
                proxy_buffering|on|off
                ssl_prefer_server_ciphers|on|off
                ssl_stapling|on|off
                ssl_session_tickets|off|on
                tcp_nopush|on|off
                tcp_nodelay|on|off
                http2|on|off
                listen|80|443 ssl|[::]:80|[::]:443 ssl|80 default_server
                proxy_set_header|Host $host|X-Real-IP $remote_addr|X-Forwarded-For $proxy_add_x_forwarded_for|X-Forwarded-Proto $scheme|Upgrade $http_upgrade|Connection "upgrade"
                add_header|Strict-Transport-Security "max-age=31536000" always|X-Content-Type-Options "nosniff" always|X-Frame-Options "SAMEORIGIN" always|Referrer-Policy "strict-origin-when-cross-origin" always
                try_files|$uri $uri/ =404|$uri $uri/ /index.html
                client_max_body_size|10m|50m|100m
                access_log|off|/var/log/nginx/access.log
                error_log|/var/log/nginx/error.log
                """);

        words(ConfKind.SYSTEMD, "Unit", """
                Description|what it is
                Documentation|documentation
                After|starts after
                Before|starts before
                Requires|needs it, stops with it
                Wants|wants it, goes on without it
                BindsTo|stops when it stops
                PartOf|restarts with it
                Requisite|needs it already running
                Conflicts|cannot run with it
                OnFailure|unit started on failure
                ConditionPathExists|starts only if a path exists
                StartLimitIntervalSec|start limit window
                StartLimitBurst|starts allowed in the window
                DefaultDependencies|usual dependencies
                """);
        words(ConfKind.SYSTEMD, "Service", """
                Type|how it starts
                ExecStart|program
                ExecStartPre|run before
                ExecStartPost|run after
                ExecCondition|run only if
                ExecStop|stop command
                ExecStopPost|run after stopping
                ExecReload|reload command
                Restart|restart when
                RestartSec|wait before restarting
                User|account
                Group|group
                DynamicUser|throwaway account
                WorkingDirectory|starting folder
                RootDirectory|chroot folder
                Environment|variables
                EnvironmentFile|variables file
                TimeoutStartSec|wait for the start
                TimeoutStopSec|wait for the stop
                RemainAfterExit|active after it exits
                PIDFile|process number file
                KillMode|how it is stopped
                KillSignal|stop signal
                StandardOutput|output to
                StandardError|errors to
                SyslogIdentifier|name in the journal
                LimitNOFILE|open files allowed
                Nice|priority
                UMask|default rights
                RuntimeDirectory|folder in /run
                StateDirectory|folder in /var/lib
                LogsDirectory|folder in /var/log
                ReadWritePaths|paths it may write
                ReadOnlyPaths|paths read only
                ProtectSystem|system read only
                ProtectHome|homes hidden
                PrivateTmp|its own /tmp
                NoNewPrivileges|cannot gain rights
                CapabilityBoundingSet|rights kept
                AmbientCapabilities|rights given
                MemoryMax|memory limit
                CPUQuota|CPU limit
                TasksMax|process limit
                OOMScoreAdjust|out-of-memory priority
                WatchdogSec|watchdog
                NotifyAccess|who may notify
                SuccessExitStatus|exit codes counted as success
                RestartPreventExitStatus|exit codes not restarted
                Slice|resource group
                """);
        words(ConfKind.SYSTEMD, "Install", """
                WantedBy|started by, at boot
                RequiredBy|needed by
                Alias|other name
                Also|enabled with it
                """);
        words(ConfKind.SYSTEMD, "Timer", """
                OnCalendar|when
                OnBootSec|after boot
                OnStartupSec|after systemd starts
                OnActiveSec|after the timer starts
                OnUnitActiveSec|every
                OnUnitInactiveSec|after it stops
                Persistent|catch up missed runs
                RandomizedDelaySec|random delay
                AccuracySec|accuracy
                Unit|unit started
                """);
        words(ConfKind.SYSTEMD, "Socket", """
                ListenStream|TCP port or socket
                ListenDatagram|UDP port
                Accept|one service per connection
                SocketUser|socket owner
                SocketMode|socket rights
                """);
        words(ConfKind.SYSTEMD, "Path", """
                PathChanged|when it changes
                PathModified|when it is written
                PathExists|when it exists
                DirectoryNotEmpty|when it is not empty
                MakeDirectory|create the folder
                """);
        SECTIONS.put(ConfKind.SYSTEMD, List.of("Unit", "Service", "Install", "Timer", "Socket", "Path", "Mount"));
        valuesOf(ConfKind.SYSTEMD, """
                Type|simple|exec|forking|oneshot|notify|idle
                Restart|on-failure|always|no|on-abnormal|on-success
                WantedBy|multi-user.target|default.target|timers.target|sockets.target|graphical.target
                After|network.target|network-online.target|docker.service|postgresql.service
                Wants|network-online.target
                KillMode|control-group|mixed|process
                StandardOutput|journal|null|append:/var/log/
                StandardError|journal|null|append:/var/log/
                ProtectSystem|strict|full|true
                ProtectHome|yes|read-only|tmpfs
                PrivateTmp|yes|no
                NoNewPrivileges|yes|no
                RemainAfterExit|yes|no
                DynamicUser|yes|no
                Persistent|true|false
                OnCalendar|daily|weekly|hourly|*-*-* 03:00:00|Mon *-*-* 06:00:00
                RestartSec|5|10s|30s
                """);

        words(ConfKind.SSHD, "", """
                Port|port
                ListenAddress|address listened on
                AddressFamily|IPv4, IPv6 or both
                HostKey|server key
                PermitRootLogin|root may sign in
                PasswordAuthentication|passwords accepted
                PubkeyAuthentication|keys accepted
                KbdInteractiveAuthentication|typed answers accepted
                ChallengeResponseAuthentication|typed answers accepted
                PermitEmptyPasswords|empty passwords accepted
                AuthenticationMethods|methods required
                AuthorizedKeysFile|keys file
                AuthorizedKeysCommand|command giving keys
                AllowUsers|only these users
                DenyUsers|users refused
                AllowGroups|only these groups
                DenyGroups|groups refused
                MaxAuthTries|tries per connection
                MaxSessions|sessions per connection
                LoginGraceTime|time to sign in
                ClientAliveInterval|check the client every
                ClientAliveCountMax|checks missed before closing
                UsePAM|PAM
                X11Forwarding|X11 windows
                AllowTcpForwarding|tunnels
                AllowAgentForwarding|agent forwarding
                GatewayPorts|tunnels open to others
                PermitTunnel|tun devices
                Subsystem|subsystem
                ForceCommand|command forced
                ChrootDirectory|chroot folder
                Banner|text before sign-in
                PrintMotd|message of the day
                LogLevel|log detail
                SyslogFacility|log facility
                Include|read other files here
                Match|rules for some users
                UseDNS|look up client names
                TrustedUserCAKeys|trusted CA keys
                AcceptEnv|variables accepted
                PermitUserEnvironment|user variables
                StrictModes|check rights of key files
                Ciphers|ciphers
                MACs|MACs
                KexAlgorithms|key exchange
                PubkeyAcceptedAlgorithms|key types accepted
                MaxStartups|connections waiting
                PidFile|process number file
                Compression|compression
                """);
        valuesOf(ConfKind.SSHD, """
                PermitRootLogin|prohibit-password|no|yes|forced-commands-only
                PasswordAuthentication|no|yes
                PubkeyAuthentication|yes|no
                KbdInteractiveAuthentication|no|yes
                PermitEmptyPasswords|no|yes
                X11Forwarding|no|yes
                AllowTcpForwarding|no|yes|local|remote
                AllowAgentForwarding|no|yes
                UsePAM|yes|no
                UseDNS|no|yes
                PrintMotd|no|yes
                AddressFamily|any|inet|inet6
                LogLevel|INFO|VERBOSE|QUIET|ERROR|DEBUG
                Match|User |Group |Address |Host |all
                Subsystem|sftp /usr/lib/openssh/sftp-server|sftp internal-sftp
                MaxAuthTries|3|6
                ClientAliveInterval|300
                """);

        words(ConfKind.WIREGUARD, "Interface", """
                PrivateKey|this machine's key
                ListenPort|UDP port
                Address|address on the network
                DNS|DNS servers
                MTU|packet size
                Table|routing table
                PreUp|before up
                PostUp|after up
                PreDown|before down
                PostDown|after down
                SaveConfig|write the state back
                FwMark|packet mark
                """);
        words(ConfKind.WIREGUARD, "Peer", """
                PublicKey|peer key
                PresharedKey|shared key
                AllowedIPs|addresses through this peer
                Endpoint|where the peer is
                PersistentKeepalive|keep the path open
                """);
        SECTIONS.put(ConfKind.WIREGUARD, List.of("Interface", "Peer"));
        valuesOf(ConfKind.WIREGUARD, """
                SaveConfig|false|true
                Table|off|auto
                PersistentKeepalive|25
                ListenPort|51820
                AllowedIPs|10.0.0.2/32|0.0.0.0/0, ::/0
                """);
    }

    private static void words(ConfKind kind, String section, String lines) {
        Map<String, Word> map = WORDS.computeIfAbsent(kind, k -> new LinkedHashMap<>());
        for (String line : lines.strip().split("\n")) {
            int bar = line.indexOf('|');
            String name = line.substring(0, bar).strip();
            map.putIfAbsent(name, new Word(name, line.substring(bar + 1).strip(), section));
        }
    }

    private static void valuesOf(ConfKind kind, String lines) {
        Map<String, List<String>> map = VALUES.computeIfAbsent(kind, k -> new LinkedHashMap<>());
        for (String line : lines.strip().split("\n")) {
            String[] parts = line.split("\\|");
            List<String> list = new ArrayList<>();
            for (int k = 1; k < parts.length; k++) {
                list.add(parts[k]);
            }
            map.put(parts[0].strip(), List.copyOf(list));
        }
    }

    /** Every word a kind knows. */
    public static Set<String> names(ConfKind kind) {
        return Collections.unmodifiableSet(WORDS.getOrDefault(kind, Map.of()).keySet());
    }

    public static Word word(ConfKind kind, String name) {
        Map<String, Word> map = WORDS.getOrDefault(kind, Map.of());
        Word exact = map.get(name);
        if (exact != null || kind != ConfKind.SSHD) {
            return exact;
        }
        for (Word word : map.values()) {
            if (word.name().equalsIgnoreCase(name)) {
                return word;
            }
        }
        return null;
    }

    public static List<String> values(ConfKind kind, String name) {
        Map<String, List<String>> map = VALUES.getOrDefault(kind, Map.of());
        List<String> exact = map.get(name);
        if (exact != null) {
            return exact;
        }
        for (Map.Entry<String, List<String>> entry : map.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue();
            }
        }
        return List.of();
    }

    /** Every hint, for the words to translate. */
    public static Set<String> hints() {
        Set<String> all = new LinkedHashSet<>();
        WORDS.values().forEach(map -> map.values().forEach(word -> all.add(word.hint())));
        all.add("section");
        return all;
    }

    // Completion

    /** Where the caret is in a file of a kind, and what is typed there. */
    public record Ask(boolean key, int from, String prefix, String name, String section, boolean bracket) {
    }

    public static Ask at(ConfKind kind, String text, int caret) {
        int at = Math.max(0, Math.min(caret, text.length()));
        int lineStart = text.lastIndexOf('\n', Math.max(0, at - 1)) + 1;
        if (at > 0 && text.charAt(at - 1) == '\n') {
            lineStart = at;
        }
        String before = text.substring(lineStart, at);
        String section = sectionAt(text, lineStart);
        if (kind == ConfKind.NGINX) {
            int stop = Math.max(Math.max(text.lastIndexOf(';', at - 1), text.lastIndexOf('{', at - 1)),
                    text.lastIndexOf('}', at - 1));
            int statementStart = Math.max(stop + 1, 0);
            String statement = text.substring(statementStart, at);
            if (statement.contains("#") && text.lastIndexOf('#', at - 1) >= lineStart) {
                return null;
            }
            String stripped = statement.stripLeading();
            int from = at;
            while (from > statementStart && !Character.isWhitespace(text.charAt(from - 1))) {
                from--;
            }
            String prefix = text.substring(from, at);
            if (!stripped.contains(" ") && !stripped.contains("\t") && !stripped.contains("\n")) {
                return new Ask(true, from, prefix, "", "", false);
            }
            String name = stripped.split("\\s+")[0];
            return new Ask(false, from, prefix, name, "", false);
        }
        String trimmed = before.stripLeading();
        if (trimmed.startsWith("#") || trimmed.startsWith(";")) {
            return null;
        }
        if (trimmed.startsWith("[")) {
            int from = lineStart + before.indexOf('[') + 1;
            return new Ask(true, from, text.substring(from, at), "", section, true);
        }
        int eq = kind == ConfKind.SSHD ? -1 : before.indexOf('=');
        if (kind == ConfKind.SSHD) {
            int space = -1;
            for (int k = 0; k < trimmed.length(); k++) {
                if (Character.isWhitespace(trimmed.charAt(k)) || trimmed.charAt(k) == '=') {
                    space = k;
                    break;
                }
            }
            if (space < 0) {
                return new Ask(true, at - trimmed.length(), trimmed, "", section, false);
            }
            String name = trimmed.substring(0, space);
            String rest = trimmed.substring(space).replaceFirst("^[\\s=]+", "");
            return new Ask(false, at - rest.length(), rest, name, section, false);
        }
        if (eq < 0) {
            return new Ask(true, at - trimmed.length(), trimmed, "", section, false);
        }
        String name = before.substring(0, eq).strip().replaceFirst("^export\\s+", "");
        String rest = before.substring(eq + 1);
        return new Ask(false, at - rest.length(), rest, name, section, false);
    }

    private static String sectionAt(String text, int lineStart) {
        int k = lineStart;
        while (k > 0) {
            int start = text.lastIndexOf('\n', k - 2) + 1;
            String line = text.substring(start, Math.max(start, k - 1)).strip();
            if (line.startsWith("[") && line.contains("]")) {
                return line.substring(1, line.indexOf(']')).strip();
            }
            if (start == 0) {
                break;
            }
            k = start;
        }
        return "";
    }

    /** What can be typed at the caret, best first. */
    public static List<Item> complete(ConfKind kind, String text, int caret) {
        Ask ask = at(kind, text, caret);
        if (ask == null) {
            return List.of();
        }
        String typed = ask.prefix().toLowerCase(Locale.ROOT);
        List<Item> out = new ArrayList<>();
        if (ask.bracket()) {
            for (String section : SECTIONS.getOrDefault(kind, List.of())) {
                if (section.toLowerCase(Locale.ROOT).startsWith(typed)) {
                    out.add(new Item(section + "]", "[" + section + "]", "section", false, ItemKind.SNIPPET, null));
                }
            }
            return out;
        }
        if (ask.key()) {
            Map<String, Word> map = WORDS.getOrDefault(kind, Map.of());
            List<Item> here = new ArrayList<>();
            List<Item> elsewhere = new ArrayList<>();
            for (Word word : map.values()) {
                if (!word.name().toLowerCase(Locale.ROOT).startsWith(typed) || word.name().equalsIgnoreCase(typed)) {
                    continue;
                }
                String insert = switch (kind) {
                    case NGINX -> ConfLexer.NGINX_BLOCKS.contains(word.name())
                            ? word.name() + " " + ShellCompletion.CARET + " {\n}" : word.name() + " "
                            + ShellCompletion.CARET + ";";
                    case SSHD -> word.name() + " ";
                    default -> word.name() + "=";
                };
                Item item = new Item(insert, word.name(), word.hint(), false,
                        kind == ConfKind.NGINX && ConfLexer.NGINX_BLOCKS.contains(word.name()) ? ItemKind.SNIPPET
                                : ItemKind.VERB, null);
                if (word.section().isEmpty() || ask.section().isEmpty()
                        || word.section().equalsIgnoreCase(ask.section())) {
                    here.add(item);
                } else {
                    elsewhere.add(item);
                }
            }
            out.addAll(here);
            out.addAll(elsewhere);
            return out;
        }
        for (String value : values(kind, ask.name())) {
            if (value.toLowerCase(Locale.ROOT).startsWith(typed) && !value.equalsIgnoreCase(typed)) {
                out.add(new Item(value, value, "", true, ItemKind.OPTION, null));
            }
        }
        return out;
    }
}
