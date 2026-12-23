package webui;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The credential types each domain issues in the demo network, with the fields an issuer fills in.
 * Any registered organisation of a domain may apply to its domain authority for accreditation
 * for that domain's types; organisations of every other domain can then verify them.
 */
public final class CredentialCatalog {

    public record Type(String id, String domain, String title, List<String> fields) {
    }

    private static final Map<String, Type> TYPES = new LinkedHashMap<>();
    private static final Map<String, String> LABELS = new LinkedHashMap<>();

    static {
        add(new Type("DegreeCredential", "education", "Degree Certificate",
                List.of("name", "rollNumber", "degree", "graduationYear")));
        add(new Type("MedicalFitnessCredential", "healthcare", "Medical Fitness Certificate",
                List.of("name", "patientId", "bloodGroup", "fitness")));
        add(new Type("BankAccountCredential", "finance", "Bank Account Certificate",
                List.of("name", "accountNumber", "accountType", "annualIncome")));
        add(new Type("CitizenIdCredential", "government", "Citizen Identity Certificate",
                List.of("name", "idNumber", "dateOfBirth", "district")));
        LABELS.put("name", "Name");
        LABELS.put("rollNumber", "Roll number");
        LABELS.put("degree", "Degree");
        LABELS.put("graduationYear", "Year of graduation");
        LABELS.put("patientId", "Patient ID");
        LABELS.put("bloodGroup", "Blood group");
        LABELS.put("fitness", "Fitness");
        LABELS.put("accountNumber", "Account number");
        LABELS.put("accountType", "Account type");
        LABELS.put("annualIncome", "Annual income");
        LABELS.put("idNumber", "ID number");
        LABELS.put("dateOfBirth", "Date of birth");
        LABELS.put("district", "District");
    }

    private CredentialCatalog() {
    }

    private static void add(Type t) {
        TYPES.put(t.id(), t);
    }

    public static Type get(String id) {
        return TYPES.get(id);
    }

    public static List<Type> all() {
        return List.copyOf(TYPES.values());
    }

    public static List<Type> ofDomain(String domain) {
        return TYPES.values().stream().filter(t -> t.domain().equals(domain)).toList();
    }

    public static String title(String id) {
        Type t = TYPES.get(id);
        return t == null ? id : t.title();
    }

    public static String label(String field) {
        return LABELS.getOrDefault(field, field);
    }

    /** Position of a field in its type, for a stable drawing order. */
    public static int order(String field) {
        int i = 0;
        for (Type t : TYPES.values()) {
            int k = t.fields().indexOf(field);
            if (k >= 0) {
                return k;
            }
            i++;
        }
        return 99;
    }
}
