// The project's own scan rules of the github-publish and github-rehearsal CI jobs (Task #1058, facts INFRA-PUBLICATION-31
// to -33 and -36). A JDK single-file source program, NOT a compiled module; it has no dependency beyond the JDK.
//
//     java build-support/PublishScan.java prepare --tree <dir> --out <dir>
//     java build-support/PublishScan.java scan --tree <dir> --accepted <path of the list inside the tree>
//                                              [--gitleaks-report <file>] [--gitleaks-copy-report <file> --copy-map <file>]
//                                              [--notes <file> [--gitleaks-notes-report <file>]]
//     java build-support/PublishScan.java --self-test
//
// It scans the exact tree that is about to be published (<dir>) and, when given, the text of the release notes, with the
// project's own rules, and folds in the findings of the established secret scanner (gitleaks), which the job runs first
// and whose report file it reads. The three rules that apply to the tree and to the notes:
//
//   email           an e-mail address (an address on a name reserved for documentation or tests - example.com/.org/.net,
//                   .example, .test, .invalid, .localhost - cannot be a real mailbox and is no finding)
//   private-host    the host name or address of a private instance or registry: this instance's own ports on a loopback
//                   or alias host, a private network address, a host name in a private zone, the private project path
//   developer-path  an absolute path of a developer's machine (a drive letter path under Users/dev, /Users/<name>, ...)
//
// one for a content that no scan reads, in the tree and in the notes:
//
//   unscanned-file  a file whose content no scan has been proved to read: (a) a file that is not plain text (a NUL byte, so also
//                   UTF-16, bytes that are not UTF-8, or a control byte other than TAB, LF, FF, CR), which no text scan can
//                   read, and (b) a plain-text file of which gitleaks did not report the canary, below. Its "text" is the
//                   SHA-256 of its content, so an entry accepts that content only: other content under the same path is a
//                   finding again. The release notes are one such finding, with no list to accept it, when gitleaks did not report
//                   the canary put before them or when they are not plain text.
//
// PROOF OF READING. gitleaks skips files by their path (an allowlist of its default configuration) and by what their first bytes
// look like (a PDF, an archive, an ELF header ...), and that list grows with its versions, so it is not copied here. Instead
// `prepare` writes a copy of every plain-text file under a neutral name (<n>.txt) with a first line KEKROPCANARY<n>, and the job runs
// gitleaks over that copy: a custom rule of build-support/gitleaks.toml reports the canary of every file it really read. A plain-text
// file whose canary is missing is `unscanned-file`; the findings of the copy are mapped back to the original path and line. The
// scan of the tree under its real names runs too, for the rules that depend on a path (a key store by its name).
//
// and two that apply to the release notes only (in the tree both forms are ordinary text):
//
//   tracker-reference    a tracker reference such as a hash sign or an exclamation mark followed by a number
//   private-gitlab-link  a path form that only the private GitLab instance serves (/-/merge_requests/ and the like)
//
// ACCEPTED LIST. A finding in the tree is accepted only by a line of the list, a tab-separated file inside the tree:
//
//     <path in the tree> TAB <rule> TAB <exact matched text> TAB <reason>
//
// An entry matches narrowly: the same file, the same rule and exactly that text (every occurrence of that text in that
// file; another text in the file is a finding again). A gitleaks finding is matched the same way, by its rule id and its
// secret; a finding with no secret (a file found by its name, such as a key store) takes the SHA-256 of the file as its text.
// An entry with no
// reason, or one that accepted nothing in this run, fails the scan, so the list cannot grow stale. Lines starting with a
// hash sign and empty lines are comments. A finding in the list file itself is accepted when it is the text field of the
// entry on that very line (the list has to name the text it accepts); the other fields are scanned like any file. The
// release notes have no list: a finding there (the project's rules, or the gitleaks report of the notes file) is always a
// failure and the text is corrected at its source.
//
// OUTPUT. A finding is printed as `file:line: rule` (the notes: `release notes:line: rule`); the matched text is NEVER
// printed, so nothing found enters a job log. Exit 0 = clean, 1 = a finding, a stale or malformed entry, 2 = usage.

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class PublishScan {

    private static final String TAG = "[publish-scan]";

    private static PrintStream out = System.out;
    private static PrintStream err = System.err;

    /** One thing found: where, by which rule, and the matched text (kept for matching, never printed). */
    record Finding(String file, int line, String rule, String text) {}

    /** One line of the accepted list. */
    record Entry(int line, String file, String rule, String text, String reason) {}

    // ---- the rules ----------------------------------------------------------------------------------------------------

    private static final Pattern EMAIL = Pattern.compile(
            "(?<![A-Za-z0-9._%+-])[A-Za-z0-9][A-Za-z0-9._%+-]*@((?:[A-Za-z0-9-]+\\.)+[A-Za-z]{2,})");

    private static final Pattern PRIVATE_HOST = Pattern.compile(String.join("|",
            // This instance's own services (the coordinator, the pages and report hosts) on a loopback or alias host.
            "(?i)\\b(?:local" + "host|127\\.0\\.0\\.1|gitlab|reports-host):89[0-9]{2}\\b",
            // Private network addresses (RFC 1918).
            "\\b10\\.[0-9]{1,3}\\.[0-9]{1,3}\\.[0-9]{1,3}\\b",
            "\\b192\\.168\\.[0-9]{1,3}\\.[0-9]{1,3}\\b",
            "\\b172\\.(?:1[6-9]|2[0-9]|3[01])\\.[0-9]{1,3}\\.[0-9]{1,3}\\b",
            // A host name in a private zone.
            "(?i)\\b[a-z0-9][a-z0-9-]*(?:\\.[a-z0-9-]+)*\\.(?:lo" + "cal|lan|intranet|corp|home\\.arpa)\\b",
            // The private project path of the GitLab instance.
            "kekrop-lab/kekrop-framework/(?:back|front)"));

    private static final Pattern DEVELOPER_PATH = Pattern.compile(String.join("|",
            // Windows paths and the MSYS form of them are matched in any case (a log or an IDE file often has them in lower case).
            "(?i:\\b[A-Za-z]:[\\\\/]{1,2}(?:Users|dev|work|projects)[\\\\/])",
            "(?<![A-Za-z0-9_.])/(?:Users|home)/[A-Za-z0-9._-]+/",
            "(?i:(?<![A-Za-z0-9_.])/[a-z]/(?:Users|dev)/)",
            "(?i:\\bAppData[\\\\/])"));

    private static final Pattern TRACKER_REFERENCE = Pattern.compile("(?<![A-Za-z0-9_&/#!-])[#!][0-9]+(?![A-Za-z0-9_])");

    private static final Pattern PRIVATE_GITLAB_LINK = Pattern.compile(
            "/-/(?:merge_requests|issues|work_items|pipelines|jobs|commits?|tree|blob|releases|milestones|tags|compare)\\b");

    private static final String[] TREE_RULES = {"email", "private-host", "developer-path"};

    /** Domains and top-level names reserved for documentation and tests: no real mailbox can be there. */
    private static boolean reservedDomain(String domain) {
        String d = domain.toLowerCase(Locale.ROOT);
        return d.equals("example.com") || d.equals("example.org") || d.equals("example.net")
                || d.endsWith(".example.com") || d.endsWith(".example.org") || d.endsWith(".example.net")
                || d.endsWith(".example") || d.endsWith(".test") || d.endsWith(".invalid") || d.endsWith(".localhost");
    }

    /** All findings of the tree rules (and, for notes, the notes rules) in one line; the text is the matched text. */
    static void scanLine(String line, boolean notes, List<String[]> found) {
        Matcher m = EMAIL.matcher(line);
        while (m.find()) {
            if (!reservedDomain(m.group(1))) {
                found.add(new String[] {"email", m.group()});
            }
        }
        collect(PRIVATE_HOST, "private-host", line, found);
        collect(DEVELOPER_PATH, "developer-path", line, found);
        if (notes) {
            collect(TRACKER_REFERENCE, "tracker-reference", line, found);
            collect(PRIVATE_GITLAB_LINK, "private-gitlab-link", line, found);
        }
    }

    private static void collect(Pattern pattern, String rule, String line, List<String[]> found) {
        Matcher m = pattern.matcher(line);
        while (m.find()) {
            found.add(new String[] {rule, m.group()});
        }
    }

    // ---- reading the list, the tree, the gitleaks report ----------------------------------------------------------------

    static List<Entry> readEntries(Path list) throws IOException {
        List<Entry> entries = new ArrayList<>();
        List<String> lines = Files.readAllLines(list, StandardCharsets.ISO_8859_1);
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i);
            if (raw.isBlank() || raw.startsWith("#")) {
                continue;
            }
            String[] f = raw.split("\t", -1);
            if (f.length != 4 || f[0].isBlank() || f[1].isBlank() || f[3].isBlank()) {
                throw new IOException("malformed entry at " + list.getFileName() + ":" + (i + 1)
                        + " (need path, rule, text, reason, separated by tabs; path, rule and reason are required)");
            }
            entries.add(new Entry(i + 1, f[0], f[1], f[2], f[3]));
        }
        return entries;
    }

    /** Plain text: strict UTF-8 and no control byte other than TAB, LF, FF and CR. Anything else is opaque to a text scan. */
    static boolean isPlainText(byte[] data) {
        for (byte b : data) {
            int v = b & 0xff;
            if (v < 32 && v != 9 && v != 10 && v != 12 && v != 13) {
                return false;
            }
        }
        try {
            StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data));
            return true;
        } catch (CharacterCodingException e) {
            return false;
        }
    }

    static String sha256(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format("%02x", b & 0xff));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Go's %q form of a string, as a gitleaks template prints it: backslash escapes inside double quotes. */
    static String unquote(String quoted) {
        if (quoted.length() < 2 || quoted.charAt(0) != '"' || quoted.charAt(quoted.length() - 1) != '"') {
            return quoted;
        }
        StringBuilder sb = new StringBuilder();
        String s = quoted.substring(1, quoted.length() - 1);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 >= s.length()) {
                sb.append(c);
                continue;
            }
            char e = s.charAt(++i);
            switch (e) {
                case 'n' -> sb.append('\n');
                case 't' -> sb.append('\t');
                case 'r' -> sb.append('\r');
                case 'x' -> {
                    sb.append((char) Integer.parseInt(s.substring(i + 1, i + 3), 16));
                    i += 2;
                }
                case 'u' -> {
                    sb.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                    i += 4;
                }
                default -> sb.append(e);
            }
        }
        return sb.toString();
    }

    /** The gitleaks report: one line per finding, `file TAB line TAB rule TAB "secret"` (the job's report template). */
    static List<Finding> readGitleaks(Path report) throws IOException {
        List<Finding> found = new ArrayList<>();
        for (String raw : Files.readAllLines(report, StandardCharsets.UTF_8)) {
            if (raw.isBlank()) {
                continue;
            }
            String[] f = raw.split("\t", 4);
            if (f.length != 4) {
                throw new IOException("unreadable line in the gitleaks report");
            }
            String file = f[0].replace('\\', '/');
            while (file.startsWith("./")) {
                file = file.substring(2);
            }
            found.add(new Finding(file, Integer.parseInt(f[1].trim()), f[2], unquote(f[3])));
        }
        return found;
    }

    private static List<Path> filesOf(Path tree) throws IOException {
        try (Stream<Path> walk = Files.walk(tree)) {
            return walk.filter(Files::isRegularFile).sorted().toList();
        }
    }

    private static String relOf(Path tree, Path file) {
        return tree.relativize(file).toString().replace('\\', '/');
    }

    /**
     * Scans the tree with the project's rules: every plain-text file, line by line. A file that is not plain text is a finding
     * `unscanned-file` whose text is the SHA-256 of its content. The plain-text files are returned in {@code plain}.
     */
    static List<Finding> scanTree(Path tree, int[] counts, List<String> plain) throws IOException {
        List<Finding> findings = new ArrayList<>();
        for (Path file : filesOf(tree)) {
            String rel = relOf(tree, file);
            if (rel.equals(".git") || rel.startsWith(".git/")) {
                continue;
            }
            byte[] data = Files.readAllBytes(file);
            if (!isPlainText(data)) {
                findings.add(new Finding(rel, 0, "unscanned-file", sha256(data)));
                continue;
            }
            plain.add(rel);
            counts[0]++;
            String[] lines = new String(data, StandardCharsets.UTF_8).split("\n", -1);
            for (int i = 0; i < lines.length; i++) {
                List<String[]> found = new ArrayList<>();
                scanLine(lines[i], false, found);
                for (String[] one : found) {
                    findings.add(new Finding(rel, i + 1, one[0], one[1]));
                }
                counts[1]++;
            }
        }
        return findings;
    }

    /** The name of the canary of copy number n. */
    static String canary(int n) {
        return String.format("KEKROPCANARY%08d", n);
    }

    /**
     * Writes the proof-of-reading copy: <out>/copy/<n>.txt is the canary line followed by the bytes of the n-th plain-text file,
     * and <out>/map.txt holds "<n> TAB <path in the tree>". The copy carries no original name, so no path allowlist applies, and
     * a text first line, so no sniffing of the first bytes applies.
     */
    static int prepare(Path tree, Path outDir) throws IOException {
        Path copy = outDir.resolve("copy");
        Files.createDirectories(copy);
        List<String> map = new ArrayList<>();
        int n = 0;
        for (Path file : filesOf(tree)) {
            String rel = relOf(tree, file);
            if (rel.equals(".git") || rel.startsWith(".git/")) {
                continue;
            }
            byte[] data = Files.readAllBytes(file);
            if (!isPlainText(data)) {
                continue;
            }
            n++;
            byte[] head = (canary(n) + "\n").getBytes(StandardCharsets.US_ASCII);
            byte[] all = new byte[head.length + data.length];
            System.arraycopy(head, 0, all, 0, head.length);
            System.arraycopy(data, 0, all, head.length, data.length);
            Files.write(copy.resolve(n + ".txt"), all);
            map.add(n + "\t" + rel);
        }
        Files.write(outDir.resolve("map.txt"), map, StandardCharsets.UTF_8);
        return n;
    }

    /** The gitleaks findings of the tree under its real names; a finding with no secret takes the SHA-256 of its file as text. */
    static List<Finding> treeReport(Path report, Path tree) throws IOException {
        List<Finding> found = new ArrayList<>();
        for (Finding f : readGitleaks(report)) {
            if (f.text().isEmpty() && Files.isRegularFile(tree.resolve(f.file()))) {
                found.add(new Finding(f.file(), f.line(), f.rule(), sha256(Files.readAllBytes(tree.resolve(f.file())))));
            } else {
                found.add(f);
            }
        }
        return found;
    }

    /**
     * The gitleaks findings of the copy, mapped back to the original path and line (the canary line is line 1 of the copy). The
     * canary of a file in the report proves that gitleaks read it; a plain-text file without it is `unscanned-file`.
     */
    static List<Finding> copyReport(Path report, Path mapFile, Path tree) throws IOException {
        Map<Integer, String> map = new LinkedHashMap<>();
        for (String line : Files.readAllLines(mapFile, StandardCharsets.UTF_8)) {
            if (!line.isBlank()) {
                int tab = line.indexOf('\t');
                map.put(Integer.parseInt(line.substring(0, tab)), line.substring(tab + 1));
            }
        }
        Set<Integer> read = new HashSet<>();
        List<Finding> found = new ArrayList<>();
        for (Finding f : readGitleaks(report)) {
            String name = f.file();
            int dot = name.indexOf('.');
            int n = dot > 0 ? Integer.parseInt(name.substring(0, dot)) : -1;
            String original = map.get(n);
            if (original == null) {
                throw new IOException("the gitleaks report of the copy names a file that is not in the map");
            }
            if (f.rule().equals("kekrop-canary")) {
                if (f.line() == 1 && f.text().equals(canary(n))) {
                    read.add(n);
                }
                continue;
            }
            found.add(new Finding(original, Math.max(1, f.line() - 1), f.rule(), f.text()));
        }
        for (Map.Entry<Integer, String> e : map.entrySet()) {
            if (!read.contains(e.getKey())) {
                found.add(new Finding(e.getValue(), 0, "unscanned-file", sha256(Files.readAllBytes(tree.resolve(e.getValue())))));
            }
        }
        return found;
    }

    /** Applies the list; returns the findings that stay, and records which entries were used. */
    static List<Finding> applyList(List<Finding> findings, String listPath, List<Entry> entries, Set<Entry> used) {
        List<Finding> left = new ArrayList<>();
        for (Finding f : findings) {
            boolean accepted = false;
            if (f.file().equals(listPath)) {
                for (Entry e : entries) {
                    if (e.line() == f.line() && !f.text().isEmpty() && e.text().equals(f.text())) {
                        accepted = true;
                    }
                }
            }
            for (Entry e : entries) {
                if (e.file().equals(f.file()) && e.rule().equals(f.rule()) && e.text().equals(f.text())) {
                    used.add(e);
                    accepted = true;
                }
            }
            if (!accepted) {
                left.add(f);
            }
        }
        return left;
    }

    // ---- the command ------------------------------------------------------------------------------------------------------

    public static void main(String[] args) {
        System.exit(run(args));
    }

    static int run(String[] args) {
        if (args.length == 1 && args[0].equals("--self-test")) {
            return selfTest();
        }
        if (args.length == 0 || !(args[0].equals("scan") || args[0].equals("prepare"))) {
            return usage();
        }
        String outDir = null;
        String copyReport = null;
        String copyMap = null;
        String tree = null;
        String accepted = null;
        String gitleaks = null;
        String notes = null;
        String gitleaksNotes = null;
        try {
            for (int i = 1; i < args.length; i++) {
                switch (args[i]) {
                    case "--tree" -> tree = args[++i];
                    case "--accepted" -> accepted = args[++i];
                    case "--gitleaks-report" -> gitleaks = args[++i];
                    case "--notes" -> notes = args[++i];
                    case "--gitleaks-notes-report" -> gitleaksNotes = args[++i];
                    case "--out" -> outDir = args[++i];
                    case "--gitleaks-copy-report" -> copyReport = args[++i];
                    case "--copy-map" -> copyMap = args[++i];
                    default -> {
                        return usage();
                    }
                }
            }
        } catch (RuntimeException e) {
            return usage();
        }
        if (tree == null) {
            return usage();
        }
        if (args[0].equals("prepare")) {
            try {
                if (outDir == null) {
                    return usage();
                }
                out.println(TAG + " prepared " + prepare(Paths.get(tree), Paths.get(outDir)) + " plain-text files for the proof of reading");
                return 0;
            } catch (IOException | RuntimeException e) {
                err.println(TAG + " FAILED: " + e.getMessage());
                return 1;
            }
        }
        if (accepted == null || (copyReport == null) != (copyMap == null)) {
            return usage();
        }
        try {
            return scan(Paths.get(tree), accepted, gitleaks == null ? null : Paths.get(gitleaks),
                    copyReport == null ? null : Paths.get(copyReport), copyMap == null ? null : Paths.get(copyMap),
                    notes == null ? null : Paths.get(notes), gitleaksNotes == null ? null : Paths.get(gitleaksNotes));
        } catch (IOException | RuntimeException e) {
            err.println(TAG + " FAILED: " + e.getMessage());
            return 1;
        }
    }

    private static int usage() {
        err.println(TAG + " usage: PublishScan prepare --tree <dir> --out <dir> | scan --tree <dir> --accepted <path in the tree>"
                + " [--gitleaks-report <file>] [--gitleaks-copy-report <file> --copy-map <file>]"
                + " [--notes <file> [--gitleaks-notes-report <file>]] | --self-test");
        return 2;
    }

    static int scan(Path tree, String listPath, Path gitleaksReport, Path copyReport, Path copyMap, Path notes, Path gitleaksNotes)
            throws IOException {
        if (!Files.isDirectory(tree)) {
            throw new IOException("not a directory: " + tree);
        }
        Path listFile = tree.resolve(listPath);
        if (!Files.isRegularFile(listFile)) {
            throw new IOException("the accepted list " + listPath + " is not in the tree");
        }
        List<Entry> entries = readEntries(listFile);
        int[] counts = new int[2];
        List<String> plain = new ArrayList<>();
        Set<Finding> all = new LinkedHashSet<>(scanTree(tree, counts, plain));
        if (gitleaksReport != null) {
            all.addAll(treeReport(gitleaksReport, tree));
        }
        if (copyReport != null) {
            all.addAll(copyReport(copyReport, copyMap, tree));
        }
        Set<Entry> used = new HashSet<>();
        List<Finding> left = applyList(new ArrayList<>(all), listPath, entries, used);

        int stale = 0;
        for (Entry e : entries) {
            if (!used.contains(e)) {
                stale++;
                err.println(listPath + ":" + e.line() + ": STALE accepted entry for " + e.file() + " (rule " + e.rule()
                        + ") accepted nothing in this run; remove it");
            }
        }
        for (Finding f : left) {
            err.println(f.file() + ":" + f.line() + ": " + f.rule());
        }

        int noteFindings = 0;
        int noteLines = 0;
        if (notes != null) {
            String[] lines = new String(Files.readAllBytes(notes), StandardCharsets.UTF_8).split("\n", -1);
            noteLines = lines.length;
            if (gitleaksNotes != null) {
                // The text was given to gitleaks with a canary first line (n = 0): without its canary in the report it was not read.
                boolean read = false;
                for (Finding f : readGitleaks(gitleaksNotes)) {
                    if (f.rule().equals("kekrop-canary")) {
                        read |= f.line() == 1 && f.text().equals(canary(0));
                        continue;
                    }
                    noteFindings++;
                    err.println("release notes:" + Math.max(1, f.line() - 1) + ": " + f.rule());
                }
                // Notes that are not plain text (UTF-16 behind the canary line, say) are as opaque as such a file of the tree.
                if (!read || !isPlainText(Files.readAllBytes(notes))) {
                    noteFindings++;
                    err.println("release notes:0: unscanned-file");
                }
            }
            for (int i = 0; i < lines.length; i++) {
                List<String[]> found = new ArrayList<>();
                scanLine(lines[i], true, found);
                for (String[] one : found) {
                    noteFindings++;
                    err.println("release notes:" + (i + 1) + ": " + one[0]);
                }
            }
        }
        out.println(TAG + " scanned " + counts[0] + " text files (" + counts[1] + " lines)"
                + (notes != null ? " and the release notes (" + noteLines + " lines)" : "")
                + ": " + (left.size() + noteFindings) + " finding(s), " + stale + " stale entr" + (stale == 1 ? "y" : "ies")
                + ", " + used.size() + " entr" + (used.size() == 1 ? "y" : "ies") + " in use");
        if (!left.isEmpty() || noteFindings > 0 || stale > 0) {
            err.println(TAG + " FAILED: nothing is pushed. A finding is removed at its source, or accepted by a line of "
                    + listPath + " with its reason; the matched text is not printed.");
            return 1;
        }
        return 0;
    }

    // ---- self-test ---------------------------------------------------------------------------------------------------------

    private static int failures;

    private static void check(String name, boolean ok) {
        if (!ok) {
            failures++;
            System.err.println(TAG + " SELF-TEST FAILED: " + name);
        }
    }

    private static Path put(Path tree, String rel, String content) throws IOException {
        Path p = tree.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, content, StandardCharsets.ISO_8859_1);
        return p;
    }

    private static void deleteTree(Path root) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    /** Runs scan() with the output captured; returns {exit code, stdout+stderr}. */
    private static Object[] scanCaptured(Path tree, Path gitleaks, Path notes) throws IOException {
        return scanCaptured(tree, gitleaks, notes, null);
    }

    private static Object[] scanCaptured(Path tree, Path gitleaks, Path notes, Path gitleaksNotes) throws IOException {
        return scanCaptured(tree, gitleaks, null, null, notes, gitleaksNotes);
    }

    private static Object[] scanCaptured(Path tree, Path gitleaks, Path copyReport, Path copyMap, Path notes, Path gitleaksNotes)
            throws IOException {
        PrintStream realOut = out;
        PrintStream realErr = err;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        PrintStream sink = new PrintStream(buffer, true, StandardCharsets.UTF_8);
        out = sink;
        err = sink;
        int rc;
        try {
            rc = scan(tree, "list.txt", gitleaks, copyReport, copyMap, notes, gitleaksNotes);
        } catch (IOException e) {
            rc = -1;
        } finally {
            out = realOut;
            err = realErr;
        }
        return new Object[] {rc, buffer.toString(StandardCharsets.UTF_8)};
    }

    private static int selfTest() {
        failures = 0;
        // The planted values are assembled from pieces so that this file itself never carries one.
        String mail = "someone" + "@" + "gmail" + ".com";
        String host = "gitlab" + ":" + "8929";
        String net = "192." + "168." + "1." + "20";
        String devPath = "C:" + "\\" + "Users" + "\\" + "someone" + "\\" + "work";
        String secretLike = "AKIA" + "ABCDEFGHIJKLMNOP";
        String tab = "\t";
        Path tree = null;
        try {
            tree = Files.createTempDirectory("publish-scan-self-test");
            put(tree, "list.txt", "# comment\n");
            put(tree, "src/Clean.java", "class Clean { String a = \"user@example.org\"; String b = \"x@kekrop.invalid\"; }\n");
            Object[] r = scanCaptured(tree, null, null);
            check("a clean tree passes", (int) r[0] == 0);

            // each planted kind alone fails, names file, line and rule, and never prints the value
            String[][] cases = {
                {mail, "email"}, {host, "private-host"}, {net, "private-host"}, {devPath, "developer-path"},
                {"host-" + "one." + "lo" + "cal", "private-host"}, {"/home/" + "someone" + "/proj/", "developer-path"},
                {"c:" + "\\" + "users" + "\\" + "someone" + "\\" + "work", "developer-path"},
                {"C:" + "\\" + "USERS" + "\\" + "SOMEONE", "developer-path"}, {"c:" + "/dev/" + "x/", "developer-path"},
                {"appdata" + "\\" + "local", "developer-path"},
                {"http://localhost:8080/x", null}, {"127.0.0.1", null}, {"a note #12 or !34", null}};
            for (String[] c : cases) {
                put(tree, "src/Planted.txt", "line one\nvalue " + c[0] + " here\n");
                r = scanCaptured(tree, null, null);
                String output = (String) r[1];
                if (c[1] == null) {
                    check("'" + c[1] + "' loopback or tracker text in the tree is no finding: " + c[0].length(), (int) r[0] == 0);
                    continue;
                }
                check("a planted " + c[1] + " fails", (int) r[0] == 1);
                check("the finding names file, line and rule", output.contains("src/Planted.txt:2: " + c[1]));
                check("the finding does not show the value", !output.contains(c[0]));
            }
            Files.delete(tree.resolve("src/Planted.txt"));

            // a file that is not plain text is opaque to every text scan: a finding that carries the SHA-256 of its content
            byte[] zip = {'P', 'K', 3, 4, 't', 'e', 'x', 't'};
            Files.write(tree.resolve("src/nul.dat"), new byte[] {'a', 0, 'b'});
            Files.write(tree.resolve("src/utf16.txt"), (host + "\n").getBytes(StandardCharsets.UTF_16LE));
            Files.write(tree.resolve("src/latin.txt"), new byte[] {'x', (byte) 0xe9, '\n'});
            Files.write(tree.resolve("src/zip.bin"), zip);
            // plain text is not a finding, whatever its first bytes look like (the proof of reading covers it)
            Files.write(tree.resolve("src/pdflike.txt"), ("%PDF-1.4\n\u007f ok \u00e9\u4e2d\ud83d\ude00\n").getBytes(StandardCharsets.UTF_8));
            String[] opaque = {"src/nul.dat", "src/utf16.txt", "src/latin.txt", "src/zip.bin"};
            r = scanCaptured(tree, null, null);
            String unscanned = (String) r[1];
            check("files that are not plain text fail the scan", (int) r[0] == 1);
            for (String f : opaque) {
                check("the file " + f + " is an unscanned-file finding", unscanned.contains(f + ":0: unscanned-file"));
            }
            check("a plain-text file with a PDF-like start and a DEL, accents, CJK and an emoji is no finding", !unscanned.contains("pdflike"));
            check("the UTF-16 file's content is not shown", !unscanned.contains(host));
            StringBuilder accepted = new StringBuilder();
            for (String f : opaque) {
                accepted.append(f).append(tab).append("unscanned-file").append(tab)
                        .append(sha256(Files.readAllBytes(tree.resolve(f)))).append(tab).append("a test file\n");
            }
            put(tree, "list.txt", accepted.toString());
            r = scanCaptured(tree, null, null);
            check("an entry with the SHA-256 of the content accepts the file", (int) r[0] == 0);
            Files.write(tree.resolve("src/nul.dat"), new byte[] {'a', 0, 'c'});
            r = scanCaptured(tree, null, null);
            check("other content under the same path is a finding again",
                    (int) r[0] == 1 && ((String) r[1]).contains("src/nul.dat:0: unscanned-file"));
            check("and the old entry is stale", ((String) r[1]).contains("STALE"));
            put(tree, "list.txt", accepted.toString().replace("src/zip.bin", "src/other.bin"));
            Files.write(tree.resolve("src/nul.dat"), new byte[] {'a', 0, 'b'});
            r = scanCaptured(tree, null, null);
            check("an entry for another path does not accept it", (int) r[0] == 1 && ((String) r[1]).contains("src/zip.bin:0: unscanned-file"));
            for (String f : opaque) {
                Files.delete(tree.resolve(f));
            }
            Files.delete(tree.resolve("src/pdflike.txt"));
            put(tree, "list.txt", "# comment\n");

            // the proof of reading: a copy with canaries, the report of gitleaks over it, mapped back
            put(tree, "src/a.txt", "one\ntwo\n");
            put(tree, "src/b.txt", "three\n");
            Path prep = tree.resolveSibling(tree.getFileName() + "-prep");
            check("prepare writes the copy of every plain-text file", prepare(tree, prep) == 4);
            Map<String, Integer> nums = new LinkedHashMap<>();
            for (String line : Files.readAllLines(prep.resolve("map.txt"), StandardCharsets.UTF_8)) {
                nums.put(line.substring(line.indexOf('\t') + 1), Integer.parseInt(line.substring(0, line.indexOf('\t'))));
            }
            int na = nums.get("src/a.txt");
            int nb = nums.get("src/b.txt");
            nums.keySet().forEach(k -> {
                try {
                    String first = Files.readAllLines(prep.resolve("copy").resolve(nums.get(k) + ".txt"), StandardCharsets.ISO_8859_1).get(0);
                    check("the copy of " + k + " starts with its canary", first.equals(canary(nums.get(k))));
                } catch (IOException e) {
                    check("copy readable: " + e.getMessage(), false);
                }
            });
            Path copyRep = tree.resolveSibling(tree.getFileName() + "-copy-report.txt");
            StringBuilder rep = new StringBuilder();
            for (int n : nums.values()) {
                if (n != nb) {
                    rep.append(n).append(".txt").append(tab).append(1).append(tab).append("kekrop-canary").append(tab).append('"')
                            .append(canary(n)).append("\"\n");
                }
            }
            rep.append(na).append(".txt").append(tab).append(3).append(tab).append("github-pat").append(tab).append('"')
                    .append(secretLike).append("\"\n");
            Files.writeString(copyRep, rep.toString());
            r = scanCaptured(tree, null, copyRep, prep.resolve("map.txt"), null, null);
            check("a file whose canary is missing is unscanned-file", (int) r[0] == 1 && ((String) r[1]).contains("src/b.txt:0: unscanned-file"));
            check("a finding of the copy is mapped back to the original line (the canary line is not counted)",
                    ((String) r[1]).contains("src/a.txt:2: github-pat"));
            check("the secret of the copy is not shown", !((String) r[1]).contains(secretLike));
            check("a file whose canary is reported is read", !((String) r[1]).contains("src/a.txt:0:"));
            StringBuilder late = new StringBuilder();
            for (int n : nums.values()) {
                late.append(n).append(".txt").append(tab).append(n == nb ? 9 : 1).append(tab).append("kekrop-canary").append(tab)
                        .append('"').append(canary(n)).append("\"\n");
            }
            Files.writeString(copyRep, late.toString());
            r = scanCaptured(tree, null, copyRep, prep.resolve("map.txt"), null, null);
            check("a canary that is not at line 1 proves nothing",
                    (int) r[0] == 1 && ((String) r[1]).contains("src/b.txt:0: unscanned-file"));
            StringBuilder everyone = new StringBuilder();
            for (int n : nums.values()) {
                everyone.append(n).append(".txt").append(tab).append(1).append(tab).append("kekrop-canary").append(tab).append('"')
                        .append(canary(n)).append("\"\n");
            }
            Files.writeString(copyRep, everyone.toString());
            r = scanCaptured(tree, null, copyRep, prep.resolve("map.txt"), null, null);
            check("every canary reported and no finding: clean", (int) r[0] == 0);
            Files.delete(copyRep);
            deleteTree(prep);
            Files.delete(tree.resolve("src/a.txt"));
            Files.delete(tree.resolve("src/b.txt"));

            // the list: a narrow entry accepts that text in that file and no other text there
            put(tree, "src/Old.java", "String a = \"" + mail + "\";\nString b = \"other" + "@" + "mail" + ".org\";\n");
            put(tree, "list.txt", "src/Old.java" + tab + "email" + tab + mail + tab + "a fixture\n");
            r = scanCaptured(tree, null, null);
            check("another text in the same file is a finding again", (int) r[0] == 1 && ((String) r[1]).contains("src/Old.java:2: email")
                    && !((String) r[1]).contains("src/Old.java:1:"));
            check("the list file's own entry text is not a finding", !((String) r[1]).contains("list.txt:"));
            put(tree, "src/Old.java", "String a = \"" + mail + "\"; String b = \"" + mail + "\";\n");
            r = scanCaptured(tree, null, null);
            check("every occurrence of an accepted text in that file is accepted", (int) r[0] == 0);
            // the same text in ANOTHER file is not accepted
            put(tree, "src/Other.java", "String a = \"" + mail + "\";\n");
            r = scanCaptured(tree, null, null);
            check("the same text in another file is a finding", (int) r[0] == 1 && ((String) r[1]).contains("src/Other.java:1: email"));
            Files.delete(tree.resolve("src/Other.java"));

            // a stale entry, an entry with no reason, and a wrong rule
            put(tree, "list.txt", "src/Old.java" + tab + "email" + tab + mail + tab + "a fixture\n"
                    + "src/Gone.java" + tab + "email" + tab + "x" + "@" + "nowhere" + ".org" + tab + "was needed once\n");
            r = scanCaptured(tree, null, null);
            check("an entry that accepted nothing fails the scan", (int) r[0] == 1 && ((String) r[1]).contains("list.txt:2: STALE"));
            put(tree, "list.txt", "src/Old.java" + tab + "email" + tab + mail + tab + "\n");
            r = scanCaptured(tree, null, null);
            check("an entry without a reason is refused", (int) r[0] == -1);
            put(tree, "list.txt", "src/Old.java" + tab + "private-host" + tab + mail + tab + "wrong rule\n");
            r = scanCaptured(tree, null, null);
            check("an entry of another rule accepts nothing", (int) r[0] == 1);
            put(tree, "list.txt", "src/Old.java" + tab + "email" + tab + mail + tab + "a fixture\n");

            // gitleaks findings: reported by rule, accepted by file + rule + secret, never shown
            Path report = tree.resolveSibling(tree.getFileName() + "-report.txt");
            Files.writeString(report, "src/Old.java" + tab + "1" + tab + "generic-api-key" + tab + "\"" + secretLike + "\"\n");
            r = scanCaptured(tree, report, null);
            check("a gitleaks finding fails", (int) r[0] == 1 && ((String) r[1]).contains("src/Old.java:1: generic-api-key"));
            check("a gitleaks finding does not show the secret", !((String) r[1]).contains(secretLike));
            put(tree, "list.txt", "src/Old.java" + tab + "email" + tab + mail + tab + "a fixture\n"
                    + "src/Old.java" + tab + "generic-api-key" + tab + secretLike + tab + "a documented example\n");
            r = scanCaptured(tree, report, null);
            check("an accepted gitleaks finding passes", (int) r[0] == 0);
            // a finding with no secret (a file found by its name) takes the SHA-256 of the file, and so does the opaque file itself
            Files.writeString(report, "src/Key.p12" + tab + "0" + tab + "pkcs12-file" + tab + "\"\"\n");
            Files.write(tree.resolve("src/Key.p12"), new byte[] {0, 1, 2});
            String keyHash = sha256(new byte[] {0, 1, 2});
            put(tree, "list.txt", "src/Old.java" + tab + "email" + tab + mail + tab + "a fixture\n"
                    + "src/Key.p12" + tab + "pkcs12-file" + tab + tab + "no hash: not accepted\n");
            r = scanCaptured(tree, report, null);
            check("an entry with no hash does not accept a file found by its name", (int) r[0] == 1);
            put(tree, "list.txt", "src/Old.java" + tab + "email" + tab + mail + tab + "a fixture\n"
                    + "src/Key.p12" + tab + "pkcs12-file" + tab + keyHash + tab + "a throwaway key store of a test\n"
                    + "src/Key.p12" + tab + "unscanned-file" + tab + keyHash + tab + "a throwaway key store of a test\n");
            r = scanCaptured(tree, report, null);
            check("entries that name the SHA-256 of the file accept it", (int) r[0] == 0);
            Files.write(tree.resolve("src/Key.p12"), new byte[] {0, 1, 3});
            r = scanCaptured(tree, report, null);
            check("another content under the same name is a finding again", (int) r[0] == 1);
            Files.delete(tree.resolve("src/Key.p12"));
            Files.delete(report);
            put(tree, "list.txt", "src/Old.java" + tab + "email" + tab + mail + tab + "a fixture\n");

            // the release notes: a tracker reference, a private link and an address fail; the text is never shown
            Path notes = tree.resolveSibling(tree.getFileName() + "-notes.md");
            String[][] noteCases = {
                {"Fixed in #123", "tracker-reference"}, {"see !45", "tracker-reference"},
                {"see " + "http://" + host + "/x", "private-host"}, {"see https://x.example.org/p/-/merge_requests/3", "private-gitlab-link"},
                {"write to " + mail, "email"}};
            for (String[] c : noteCases) {
                Files.writeString(notes, "# Release\n\n- " + c[0] + "\n", StandardCharsets.UTF_8);
                r = scanCaptured(tree, null, notes);
                check("the notes with " + c[1] + " fail", (int) r[0] == 1 && ((String) r[1]).contains("release notes:3: " + c[1]));
                check("the notes finding does not show the text", !((String) r[1]).contains(c[0].substring(c[0].length() - 6)));
            }
            // a gitleaks finding in the notes is a finding with the notes' line, never accepted, never shown
            Path notesReport = tree.resolveSibling(tree.getFileName() + "-notes-report.txt");
            Files.writeString(notes, "# Release\n\nfine text\n", StandardCharsets.UTF_8);
            String notesCanary = "notes.txt" + tab + "1" + tab + "kekrop-canary" + tab + "\"" + canary(0) + "\"\n";
            Files.writeString(notesReport, notesCanary + "notes.txt" + tab + "4" + tab + "github-pat" + tab + "\"" + secretLike + "\"\n");
            r = scanCaptured(tree, null, notes, notesReport);
            check("a gitleaks finding in the notes fails with the notes line (the canary line is not counted)",
                    (int) r[0] == 1 && ((String) r[1]).contains("release notes:3: github-pat") && !((String) r[1]).contains(secretLike));
            Files.writeString(notesReport, "notes.txt" + tab + "4" + tab + "github-pat" + tab + "\"" + secretLike + "\"\n");
            r = scanCaptured(tree, null, notes, notesReport);
            check("notes without their canary in the report were not read",
                    (int) r[0] == 1 && ((String) r[1]).contains("release notes:0: unscanned-file"));
            Files.writeString(notesReport, notesCanary);
            r = scanCaptured(tree, null, notes, notesReport);
            check("notes with their canary and no finding are clean", (int) r[0] == 0);
            Path wide = tree.resolveSibling(tree.getFileName() + "-wide-notes.md");
            Files.write(wide, "text\n".getBytes(StandardCharsets.UTF_16LE));
            r = scanCaptured(tree, null, wide, notesReport);
            check("notes that are not plain text are not read, whatever the canary says",
                    (int) r[0] == 1 && ((String) r[1]).contains("release notes:0: unscanned-file"));
            Files.delete(wide);
            Files.delete(notesReport);
            Files.writeString(notes, "# Release 1.2.3\n\nColour #fff and &#39; and a plain text.\n- Fixed the idempotent retry.\n",
                    StandardCharsets.UTF_8);
            r = scanCaptured(tree, null, notes);
            check("clean notes pass", (int) r[0] == 0);
            Files.delete(notes);
        } catch (IOException e) {
            check("self-test I/O: " + e.getMessage(), false);
        } finally {
            if (tree != null) {
                try {
                    deleteTree(tree);
                } catch (IOException ignored) {
                    // a leftover temporary directory is not a test result
                }
            }
        }
        if (failures > 0) {
            System.err.println(TAG + " self-test FAILED: " + failures + " check(s)");
            return 1;
        }
        System.out.println(TAG + " self-test OK - the rules find an address, a private host, a private network address, a developer path;"
                + " the list accepts narrowly, refuses a stale or reasonless entry; no finding prints its text;"
                + " the notes rules fail on a tracker reference and a private link");
        return 0;
    }
}
