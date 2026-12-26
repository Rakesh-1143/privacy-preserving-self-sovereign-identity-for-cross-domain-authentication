package webui;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The project's own source code, for the website. The build packs the source files next to the
 * classes compiled from them (see the resources section of pom.xml), so what the pages show is the
 * code that is running, not a copy pasted into the page.
 *
 * <p>Three things are read from every file:
 * <ul>
 * <li>its methods, with their first and last line;</li>
 * <li>its marked comments, written as {@code [Technology] name: text}, {@code [Technique] name: text}
 * or {@code [Algorithm P4.2] name: text}, where P4.2 is step 2 of algorithm P4;</li>
 * <li>its one-line description, from the comment above the class.</li>
 * </ul>
 * {@link #FLOWS} lists the methods that each button of the portals runs, in order.
 */
public final class CodeCatalog {

    public record Symbol(String name, int start, int end) {
    }

    /** @param ids algorithm steps such as P4.2, empty for technologies and techniques */
    public record Marker(int line, String kind, List<String> ids, String name, String text) {
    }

    public record SourceFile(String name, String path, String group, String about, String text, List<Symbol> symbols,
            List<Marker> markers) {

        /** The method with this name; of several overloads, the longest one, which does the work. */
        public Symbol symbol(String method) {
            return symbols.stream().filter(s -> s.name().equals(method))
                    .max((a, b) -> Integer.compare(a.end() - a.start(), b.end() - b.start())).orElse(null);
        }
    }

    /** One step of a flow: Class.method, or ledger:method:Contract.function for a registry call. */
    public record Step(String ref, String note) {
    }

    public record Flow(String id, String page, String title, List<Step> steps) {
    }

    private static final Pattern MARKER = Pattern
            .compile("//\\s*\\[(Technology|Technique|Algorithm)((?: [DP]\\d\\.\\d)*)\\] ([^:]+): (.+)");
    private static final Pattern MEMBER = Pattern.compile("(?m)^    (?! )([^=;\\n/*]*?)(\\w+)\\(");
    private static final Pattern JS_FUNCTION = Pattern.compile("(?m)^(?:  )?((?:async )?function )(\\w+)\\(");

    private static final Map<String, SourceFile> FILES = new LinkedHashMap<>();
    static final List<Flow> FLOWS = new ArrayList<>();

    static {
        files("Smart contracts", "/source/solidity/", "contracts/contracts/", "DIDRegistry.sol", "TrustRegistry.sol",
                "RevocationRegistry.sol");
        files("Protocol roles", "/source/java/PPSSI/roles/", "src/main/java/PPSSI/roles/", "Consortium.java",
                "DomainAuthority.java", "Issuer.java", "Holder.java", "Verifier.java", "VerificationResult.java");
        files("W3C identity formats", "/source/java/PPSSI/did/", "src/main/java/PPSSI/did/", "DID.java",
                "DIDDocuments.java", "DIDResolver.java");
        files("W3C identity formats", "/source/java/PPSSI/vc/", "src/main/java/PPSSI/vc/", "VCFormat.java");
        files("Cryptography", "/source/java/PPSSI/crypto/", "src/main/java/PPSSI/crypto/", "Curve.java",
                "DomainParameters.java", "SchnorrProof.java", "Codec.java");
        files("Base paper (DisIMS)", "/source/java/DisIMS/", "src/main/java/DisIMS/", "DisIMS.java", "CAKey.java",
                "UKey.java", "Credential.java", "CredentialPI.java");
        files("Base paper (DisIMS)", "/source/java/DisIMS/Utility/", "src/main/java/DisIMS/Utility/",
                "DisIMSUtiltities.java");
        files("Ledger", "/source/java/PPSSI/ledger/", "src/main/java/PPSSI/ledger/", "Ledger.java", "InMemoryLedger.java",
                "EthereumLedger.java");
        files("Web server", "/source/java/webui/", "src/main/java/webui/", "DemoServer.java", "Portal.java", "DataStore.java",
                "CredentialCatalog.java", "CertificateImage.java", "CertificateDesign.java",
                "CertificateArt.java", "QrCode.java", "LoggingLedger.java", "PPSSIScenario.java",
                "BaseAlgorithms.java", "CodeCatalog.java");
        files("Web pages", "/webui/", "src/main/resources/webui/", "index.html", "portal.js", "steps.js", "design.js", "panels.js", "code.js",
                "wizard.js", "wizard.css");

        flow("start", "Overview", "Start the server", "DemoServer.main|Reads the port and the ledger to use",
                "DemoServer.start|Opens the REST API and the pages", "DemoServer.api|Sends each request to its portal",
                "Portal.ensureStarted|Brings back the saved data, or creates the ledger and admits the four domains",
                "DataStore.load|Reads the data file", "Portal.restore|Rebuilds every role from it");
        flow("save", "Overview", "Save the data", "Portal.handle|After every action that changes something",
                "Portal.snapshot|Collects the registries, organisations, wallets and requests",
                "DataStore.save|Writes them to a file on this computer");

        flow("admit-domain", "Consortium", "Admit a domain", "Portal.admitDomain|Checks the name",
                "DomainParameters.setup|DisIMS Setup for the new domain", "Consortium.admitDomain|Signed by the consortium",
                "ledger:registerDomain:TrustRegistry.registerDomain|Records the domain and its authority",
                "DomainAuthority.publish|Publishes the parameters", "DIDDocuments.domainDocument|Builds the W3C DID document",
                "ledger:registerDID:DIDRegistry.register|Stores the document");
        flow("domain-active", "Consortium", "Suspend or reactivate", "Portal.setDomainActive|Finds the domain",
                "Consortium.suspendDomain|Signed by the consortium",
                "ledger:setDomainActive:TrustRegistry.setDomainActive|Every verifier sees the change at once");

        flow("delete-domain", "Consortium", "Delete a domain", "Portal.deleteDomain|Only when it has no organisations",
                "Consortium.suspendDomain|Signed by the consortium",
                "ledger:setDomainActive:TrustRegistry.setDomainActive|The domain stays on the ledger, switched off");

        flow("decide", "Domain authority", "Approve an application", "Portal.decide|Finds the application",
                "DomainAuthority.accredit|Signed by the domain authority",
                "ledger:accreditIssuer:TrustRegistry.accreditIssuer|Only this domain's authority may write it");
        flow("trust", "Domain authority", "Set a trust rule", "Portal.setTrust|Reads the tick box",
                "DomainAuthority.trust|Signed by the verifying domain",
                "ledger:setCrossDomainTrust:TrustRegistry.setCrossDomainTrust|Saves the rule",
                "ledger:isTrusted:TrustRegistry.isTrusted|How verifiers read it later");
        flow("withdraw", "Domain authority", "Withdraw accreditation", "Portal.withdraw|Finds the organisation",
                "DomainAuthority.withdrawAccreditation|Signed by the domain authority",
                "ledger:accreditIssuer:TrustRegistry.accreditIssuer|Sets the accreditation to false");

        flow("delete-application", "Domain authority", "Delete an application",
                "Portal.deleteApplication|Removes it from the list; the ledger does not change");

        flow("register", "Organisation", "Register an organisation", "Portal.registerOrg|Checks the name and domain",
                "Issuer.Issuer|Reads the domain parameters", "CAKey.genKeys|DisIMS CKeyGen", "Issuer.register|Publishes the DID",
                "DIDDocuments.issuerDocument|Builds the W3C DID document",
                "ledger:registerDID:DIDRegistry.register|Stores the document");
        flow("apply", "Organisation", "Apply for accreditation", "Portal.apply|Checks the credential type",
                "Portal.addApplication|Sends it to the domain authority");
        flow("issue", "Organisation", "Sign and issue", "Portal.issue|Collects the values",
                "CredentialCatalog.validate|Stops wrong values before signing", "Issuer.issue|Checks the nonce and the key proof",
                "SchnorrProof.verify|Does the holder own the key?", "VCFormat.encodeAttribute|Hashes every attribute",
                "Credential.generate|DisIMS Issue", "Holder.receive|The wallet checks what it got",
                "Credential.userVerify|DisIMS UserVerify");
        flow("revoke", "Organisation", "Revoke a certificate", "Portal.revoke|Finds the credential",
                "Issuer.revoke|Looks up the credential key",
                "ledger:revokeByIssuer:RevocationRegistry.revokeByIssuer|Publishes the key");

        flow("delete-credential", "Organisation", "Delete a certificate", "Portal.deleteCredential|Finds the certificate",
                "Issuer.revoke|Cancels it first, if it is still active",
                "ledger:revokeByIssuer:RevocationRegistry.revokeByIssuer|The cancellation stays on the ledger",
                "Portal.eraseCredential|Then erases it from the organisation and the wallet");
        flow("delete-org", "Organisation", "Delete the organisation", "Portal.deleteOrg|Finds the organisation",
                "Issuer.deactivate|Signed by the organisation itself",
                "ledger:deactivateDID:DIDRegistry.deactivate|The DID stays on the ledger, switched off",
                "Portal.eraseCredential|Erases the certificates it issued");

        flow("wallet", "Holder wallet", "Create a wallet", "Portal.createWallet|Opens the wallet",
                "Holder.Holder|Makes a master secret that stays in the wallet");
        flow("request-credential", "Holder wallet", "Request a credential", "Portal.requestCredential|Checks the type",
                "Issuer.newIssuanceNonce|One-time nonce from the issuer", "Holder.requestCredential|Makes the request",
                "Holder.deriveBeta|A new key for this credential", "SchnorrProof.prove|Proves it owns the key");
        flow("respond", "Holder wallet", "Share a proof", "Portal.respond|Adds the details the holder ticked",
                "Holder.present|Builds the W3C presentation", "CredentialPI.show|DisIMS Show",
                "DisIMSUtiltities.bindContext|Ties the proof to the verifier and nonce", "Verifier.verify|The 7 checks",
                "CredentialPI.check|DisIMS Check");
        flow("certificate", "Holder wallet", "Download the picture", "Portal.certificate|Finds the credential",
                "CertificateImage.render|Draws the certificate", "CertificateImage.embed|Hides the signed credential in it");
        flow("lost", "Holder wallet", "Report a lost certificate", "Portal.revoke|Finds the credential",
                "Holder.reportLost|Proves ownership", "SchnorrProof.prove|Schnorr proof",
                "ledger:reportLost:RevocationRegistry.reportLost|Publishes the key with the proof");

        flow("delete-own-credential", "Holder wallet", "Delete a certificate", "Portal.deleteCredential|Finds the certificate",
                "Holder.reportLost|Cancels it first, if it is still active, with proof of ownership",
                "ledger:reportLost:RevocationRegistry.reportLost|The cancellation stays on the ledger",
                "Portal.eraseCredential|Then erases it everywhere", "Holder.forget|Its key can never be made again");
        flow("delete-request", "Holder wallet", "Delete a request", "Portal.deleteIssueRequest|Removes it from the list",
                "Issuer.cancelRequest|The nonce stops working", "Holder.cancelRequest|The key made for it is dropped");
        flow("delete-wallet", "Holder wallet", "Delete the wallet", "Portal.deleteWallet|Finds the wallet",
                "Holder.reportLost|Cancels each active certificate",
                "ledger:reportLost:RevocationRegistry.reportLost|The cancellations stay on the ledger",
                "Portal.eraseCredential|Erases the certificates, then the wallet with its master secret");

        flow("verify-request", "Verifier", "Create a request", "Portal.newVerifyRequest|Reads the details needed",
                "Verifier.createRequest|Fresh nonce, valid for 5 minutes");
        flow("verify", "Verifier", "Verify a proof", "Verifier.verify|The 7 checks",
                "DIDResolver.resolveIssuer|Issuer key and domain parameters",
                "ledger:isAccredited:TrustRegistry.isAccredited|Is the issuer accredited?",
                "ledger:isTrusted:TrustRegistry.isTrusted|Does this domain trust that one?",
                "CredentialPI.check|DisIMS Check", "ledger:revocations:RevocationRegistry.revokedAt|Published keys",
                "Portal.verifyAndExplain|Turns the first failed check into the headline");
        flow("delete-verify-request", "Verifier", "Delete a request or result",
                "Portal.deleteVerifyRequest|Removes it from the list", "Verifier.cancelRequest|The nonce stops working");
        flow("photo", "Verifier", "Check a certificate picture", "Portal.photo|Reads the upload",
                "CertificateImage.extract|Finds the hidden credential", "CertificateImage.render|Draws the original again",
                "CertificateImage.compare|Compares pixel by pixel", "Holder.present|The wallet proves ownership",
                "Verifier.verify|The 7 checks", "CertificateImage.markChanges|Boxes the edited area");

        flow("tests", "Attack tests", "Run all tests", "PPSSIScenario.doStep|One case per test",
                "Verifier.verify|Decides every case", "CredentialPI.check|Catches altered values",
                "ledger:revocations:RevocationRegistry.revokedAt|Catches revoked credentials");
        flow("forge", "Attack tests", "Edit and send a picture", "Portal.photo|Reads the edited picture",
                "CertificateImage.extract|Finds the hidden credential", "CertificateImage.compare|Finds the edited area",
                "CertificateImage.markChanges|Boxes it in red");

        flow("chain", "Blockchain", "Send a transaction", "LoggingLedger.tx|Records every call and its result",
                "EthereumLedger.send|Simulates, signs and waits for the receipt",
                "ledger:registerDID:DIDRegistry.register|DID documents",
                "ledger:accreditIssuer:TrustRegistry.accreditIssuer|Accreditation",
                "ledger:revokeByIssuer:RevocationRegistry.revokeByIssuer|Revocation");
    }

    private CodeCatalog() {
    }

    private static void files(String group, String resourceDir, String repoDir, String... names) {
        for (String n : names) {
            String text;
            try (InputStream in = CodeCatalog.class.getResourceAsStream(resourceDir + n)) {
                if (in == null) {
                    continue; // started without the packed sources; the page says so
                }
                text = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n").replace("\t", "    ");
            } catch (IOException e) {
                continue;
            }
            FILES.put(n, new SourceFile(n, repoDir + n, group, about(text), text, symbols(n, text), markers(text)));
        }
    }

    private static void flow(String id, String page, String title, String... steps) {
        FLOWS.add(new Flow(id, page, title,
                Arrays.stream(steps).map(s -> new Step(s.split("\\|")[0], s.split("\\|")[1])).toList()));
    }

    public static SourceFile file(String name) {
        return FILES.get(name);
    }

    public static List<SourceFile> all() {
        return List.copyOf(FILES.values());
    }

    /** One line of a file, without its indentation; empty when there is no such line. */
    static String code(String file, int line) {
        SourceFile f = FILES.get(file);
        String[] lines = f == null ? new String[0] : f.text().split("\n", -1);
        return line < 1 || line > lines.length ? "" : lines[line - 1].strip();
    }

    /** Where a line that was recorded earlier is now: the nearest line with the same code, or 0 when it is gone. */
    static int find(String file, int line, String code) {
        SourceFile f = FILES.get(file);
        if (f == null || code.isEmpty()) {
            return 0;
        }
        String[] lines = f.text().split("\n", -1);
        int best = 0;
        for (int i = 1; i <= lines.length; i++) {
            if (lines[i - 1].strip().equals(code) && (best == 0 || Math.abs(i - line) < Math.abs(best - line))) {
                best = i;
            }
        }
        return best;
    }

    /** Finds Class.method in the Java or Solidity file with that name, or null. */
    public static Symbol resolve(String ref) {
        String[] p = ref.split("\\.");
        SourceFile f = FILES.getOrDefault(p[0] + ".java", FILES.get(p[0] + ".sol"));
        return f == null ? null : f.symbol(p[1]);
    }

    // ---------------------------------------------------------------- reading a file

    static List<Marker> markers(String text) {
        List<Marker> out = new ArrayList<>();
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            Matcher m = MARKER.matcher(lines[i].strip());
            if (m.matches()) {
                String ids = m.group(2).strip();
                out.add(new Marker(i + 1, m.group(1), ids.isEmpty() ? List.of() : List.of(ids.split(" ")), m.group(3),
                        m.group(4)));
            }
        }
        return out;
    }

    static List<Symbol> symbols(String name, String text) {
        boolean js = name.endsWith(".js");
        if (!js && !name.endsWith(".java") && !name.endsWith(".sol")) {
            return List.of();
        }
        List<Symbol> out = new ArrayList<>();
        Matcher m = (js ? JS_FUNCTION : MEMBER).matcher(text);
        while (m.find()) {
            if (!js && m.group(1).startsWith("@")) {
                continue;
            }
            int params = close(text, m.end() - 1, '(', ')');
            int open = params < 0 ? -1 : text.indexOf('{', params);
            int semicolon = params < 0 ? -1 : text.indexOf(';', params);
            if (open < 0 || (semicolon >= 0 && semicolon < open)) {
                continue; // a field, an event or an interface method: no body
            }
            int end = close(text, open, '{', '}');
            if (end > 0) {
                out.add(new Symbol(m.group(2), line(text, m.start(2)), line(text, end)));
            }
        }
        return out;
    }

    private static int line(String text, int pos) {
        return (int) text.substring(0, pos).chars().filter(c -> c == '\n').count() + 1;
    }

    /** Position of the bracket that closes the one at {@code from}, skipping strings and comments. */
    private static int close(String s, int from, char open, char shut) {
        int depth = 0;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '/' && s.startsWith("//", i)) {
                i = s.indexOf('\n', i);
            } else if (c == '/' && s.startsWith("/*", i)) {
                i = s.indexOf("*/", i) + 1;
            } else if (c == '"' || c == '\'' || c == '`') {
                int j = i + 1;
                while (j < s.length() && s.charAt(j) != c && (c == '`' || s.charAt(j) != '\n')) {
                    j += s.charAt(j) == '\\' ? 2 : 1;
                }
                i = j;
            } else if (c == open) {
                depth++;
            } else if (c == shut && --depth == 0) {
                return i;
            }
            if (i < 0) {
                return -1;
            }
        }
        return -1;
    }

    private static String about(String text) {
        Matcher sol = Pattern.compile("@title (.+)").matcher(text);
        if (sol.find()) {
            return sol.group(1).strip();
        }
        Matcher m = Pattern.compile("(?s)/\\*\\*(.*?)\\*/\\s*(?:public |final |abstract )*(?:class|interface|record)").matcher(text);
        if (!m.find()) {
            return "";
        }
        String s = m.group(1).replaceAll("(?m)^\\s*\\* ?", "").replaceAll("\\{@\\w+ #?([^}]*)\\}", "$1")
                .replaceAll("<[^>]+>", "").replaceAll("\\s+", " ").strip();
        // the first sentence; "e.g. a bank" does not end one
        Matcher end = Pattern.compile("\\.(?<!e\\.g\\.|i\\.e\\.) ").matcher(s);
        return end.find() ? s.substring(0, end.start() + 1) : s;
    }

    // ---------------------------------------------------------------- GET /api/code

    public static JSONObject toJSON() {
        JSONArray fs = new JSONArray();
        for (SourceFile f : FILES.values()) {
            JSONArray syms = new JSONArray(), marks = new JSONArray();
            f.symbols().forEach(s -> syms.put(new JSONObject().put("name", s.name()).put("start", s.start()).put("end", s.end())));
            f.markers().forEach(k -> marks.put(new JSONObject().put("line", k.line()).put("kind", k.kind())
                    .put("ids", new JSONArray(k.ids())).put("name", k.name()).put("text", k.text())));
            fs.put(new JSONObject().put("name", f.name()).put("path", f.path()).put("group", f.group()).put("about", f.about())
                    .put("text", f.text()).put("symbols", syms).put("markers", marks));
        }
        JSONArray flows = new JSONArray();
        for (Flow f : FLOWS) {
            JSONArray steps = new JSONArray();
            f.steps().forEach(s -> steps.put(new JSONObject().put("ref", s.ref()).put("note", s.note())));
            flows.put(new JSONObject().put("id", f.id()).put("page", f.page()).put("title", f.title()).put("steps", steps));
        }
        return new JSONObject().put("ok", true).put("files", fs).put("flows", flows);
    }
}
