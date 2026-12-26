package webui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.junit.Test;

/** The code shown on the website is the real code, and every link into it leads somewhere. */
public class CodeCatalogTest {

    @Test
    public void showsTheFilesOfTheRepositoryUnchanged() throws Exception {
        assertEquals(40, CodeCatalog.all().size());
        for (CodeCatalog.SourceFile f : CodeCatalog.all()) {
            String onDisk = Files.readString(Path.of(f.path())).replace("\r\n", "\n").replace("\t", "    ");
            assertEquals(f.path(), onDisk, f.text());
        }
    }

    @Test
    public void everyStepOfEveryButtonLeadsToAMethod() {
        assertTrue(CodeCatalog.FLOWS.size() > 15);
        for (CodeCatalog.Flow f : CodeCatalog.FLOWS) {
            for (CodeCatalog.Step s : f.steps()) {
                if (s.ref().startsWith("ledger:")) {
                    String[] p = s.ref().split(":");
                    assertNotNull(f.id() + " " + s.ref(), CodeCatalog.resolve("InMemoryLedger." + p[1]));
                    assertNotNull(f.id() + " " + s.ref(), CodeCatalog.resolve("EthereumLedger." + p[1]));
                    assertNotNull(f.id() + " " + s.ref(), CodeCatalog.resolve(p[2]));
                } else {
                    assertNotNull(f.id() + " " + s.ref(), CodeCatalog.resolve(s.ref()));
                }
            }
        }
    }

    /** Number of steps each algorithm has on the Algorithms page; every one must be marked in the code. */
    private static final Map<String, Integer> STEPS = Map.ofEntries(Map.entry("D1", 3), Map.entry("D2", 2), Map.entry("D3", 2),
            Map.entry("D4", 3), Map.entry("D5", 2), Map.entry("D6", 5), Map.entry("D7", 4), Map.entry("D8", 3),
            Map.entry("P1", 5), Map.entry("P2", 4), Map.entry("P3", 3), Map.entry("P4", 8), Map.entry("P5", 7),
            Map.entry("P6", 7), Map.entry("P7", 5), Map.entry("P8", 4));

    @Test
    public void everyAlgorithmStepIsMarkedInsideAMethod() {
        Set<String> found = new HashSet<>();
        for (CodeCatalog.SourceFile f : CodeCatalog.all()) {
            for (CodeCatalog.Marker m : f.markers()) {
                for (String id : m.ids()) {
                    assertTrue(id + " is marked twice", found.add(id));
                    assertTrue(id + " is not inside a method of " + f.name(),
                            f.symbols().stream().anyMatch(s -> s.start() <= m.line() && m.line() <= s.end()));
                }
            }
        }
        Set<String> expected = new HashSet<>();
        STEPS.forEach((alg, n) -> {
            for (int i = 1; i <= n; i++) {
                expected.add(alg + "." + i);
            }
        });
        assertEquals(expected, found);
    }

    @Test
    public void verifierChecksPointAtTheLineThatDecided() {
        String[] code = CodeCatalog.file("Verifier.java").text().split("\n");
        PPSSI.ledger.Account gov = PPSSI.ledger.Account.simulated("gov");
        PPSSI.ledger.Ledger ledger = new PPSSI.ledger.InMemoryLedger(gov);
        PPSSI.roles.Verifier v = new PPSSI.roles.Verifier("finance", "bank", PPSSI.ledger.Account.simulated("bank"), ledger);
        PPSSI.roles.VerificationResult.Step s = v.verify("{}").failure();
        assertFalse(s.ok());
        assertTrue(code[s.line() - 1], code[s.line() - 1].contains("not a W3C Verifiable Presentation"));
    }
}
