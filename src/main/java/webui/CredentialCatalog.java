package webui;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The credential types each domain issues in the demo network, with the fields an issuer fills in.
 * Any registered organisation of a domain may apply to its domain authority for accreditation
 * for that domain's types; organisations of every other domain can then verify them.
 *
 * <p>Every field has a rule, so an issuer cannot sign a value that is obviously wrong (a month
 * that does not exist, 140 percent, an unknown blood group). A signature proves who said it, not
 * that it makes sense, so the check has to happen before signing.
 */
public final class CredentialCatalog {

    /** @param validYears how long a credential of this type is valid after it is issued */
    public record Type(String id, String domain, String title, int validYears, List<String> fields) {
    }

    /**
     * One field of a certificate.
     *
     * @param kind    text, year, date, pastDate, percent, cgpa, amount or choice
     * @param example shown as the hint in the issuer's form
     * @param options allowed values when kind is choice
     */
    public record Field(String id, String label, String kind, String example, List<String> options) {
    }

    private static final Map<String, Type> TYPES = new LinkedHashMap<>();
    private static final Map<String, Field> FIELDS = new LinkedHashMap<>();
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9 /._-]{2,39}");

    static {
        field("name", "Name", "name", "Ravi Kumar");
        // education
        field("rollNumber", "Roll number", "id", "21001A0501");
        field("degree", "Degree", "text", "B.Tech CSE");
        field("graduationYear", "Year of graduation", "year", "2026");
        field("programme", "Programme", "text", "MCA");
        field("cgpa", "CGPA", "cgpa", "8.42");
        field("completionYear", "Year of completion", "year", "2026");
        field("examination", "Examination", "text", "MCA IV Semester, June 2026");
        field("percentage", "Percentage", "percent", "78.5");
        choice("examResult", "Result", "First Class with Distinction", "First Class", "Second Class", "Pass");
        field("admissionYear", "Year of admission", "year", "2024");
        field("studyPeriod", "Period of study", "text", "2024 to 2026");
        choice("conduct", "Conduct", "Excellent", "Good", "Satisfactory");
        field("leavingDate", "Date of leaving", "pastDate", "2026-06-30");
        // healthcare
        field("patientId", "Patient ID", "id", "P-1001");
        choice("bloodGroup", "Blood group", "A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-");
        choice("fitness", "Fitness", "Fit", "Fit with restrictions", "Temporarily unfit", "Unfit");
        field("vaccine", "Vaccine", "text", "Hepatitis B");
        choice("dose", "Dose", "Dose 1", "Dose 2", "Dose 3", "Booster");
        field("vaccinationDate", "Date of vaccination", "pastDate", "2026-03-14");
        choice("disabilityType", "Type of disability", "Locomotor", "Visual", "Hearing", "Speech and language",
                "Intellectual", "Multiple");
        field("disabilityPercent", "Disability (percent)", "percent", "40");
        field("admissionDate", "Date of admission", "pastDate", "2026-02-10");
        field("dischargeDate", "Date of discharge", "pastDate", "2026-02-14");
        // finance
        field("accountNumber", "Account number", "id", "30211456789");
        choice("accountType", "Account type", "Savings", "Current", "Salary", "Fixed deposit");
        field("annualIncome", "Annual income (Rs)", "amount", "480000");
        field("balance", "Balance (Rs)", "amount", "125000");
        field("balanceDate", "Balance as on", "pastDate", "2026-12-01");
        field("loanNumber", "Loan number", "id", "HL-556710");
        choice("loanType", "Loan type", "Education loan", "Home loan", "Vehicle loan", "Personal loan");
        field("closureDate", "Date of closure", "pastDate", "2026-10-05");
        field("financialYear", "Financial year", "financialYear", "2025-26");
        field("interestPaid", "Interest earned (Rs)", "amount", "18250");
        // government
        field("idNumber", "ID number", "id", "ID-778812");
        field("dateOfBirth", "Date of birth", "pastDate", "2004-05-01");
        field("district", "District", "text", "Anantapur");
        field("certificateNumber", "Certificate number", "id", "AP-2026-004512");
        field("incomeYear", "Income year", "financialYear", "2025-26");
        field("placeOfBirth", "Place of birth", "text", "Anantapur");
        field("address", "Address", "text", "12-3-45, Gandhi Nagar, Anantapur");
        field("residentSince", "Resident since", "year", "2010");

        // The first type of each domain is the one the sample walkthrough uses.
        type("DegreeCredential", "education", "Degree Certificate", 20, "name", "rollNumber", "degree", "graduationYear");
        type("ProvisionalCredential", "education", "Provisional Certificate", 1, "name", "rollNumber", "programme",
                "completionYear");
        type("MarksMemoCredential", "education", "Consolidated Marks Memo", 20, "name", "rollNumber", "programme", "cgpa",
                "percentage", "examResult");
        type("BonafideCredential", "education", "Bonafide Certificate", 1, "name", "rollNumber", "programme",
                "admissionYear");
        type("StudyConductCredential", "education", "Study and Conduct Certificate", 5, "name", "rollNumber", "studyPeriod",
                "conduct");
        type("TransferCredential", "education", "Transfer Certificate", 5, "name", "rollNumber", "programme", "leavingDate");

        type("MedicalFitnessCredential", "healthcare", "Medical Fitness Certificate", 1, "name", "patientId", "bloodGroup",
                "fitness");
        type("VaccinationCredential", "healthcare", "Vaccination Certificate", 10, "name", "patientId", "vaccine", "dose",
                "vaccinationDate");
        type("BloodGroupCredential", "healthcare", "Blood Group Certificate", 10, "name", "patientId", "bloodGroup");
        type("DisabilityCredential", "healthcare", "Disability Certificate", 5, "name", "patientId", "disabilityType",
                "disabilityPercent");
        type("DischargeCredential", "healthcare", "Discharge Certificate", 5, "name", "patientId", "admissionDate",
                "dischargeDate");

        type("BankAccountCredential", "finance", "Bank Account Certificate", 1, "name", "accountNumber", "accountType",
                "annualIncome");
        type("BalanceCredential", "finance", "Account Balance Certificate", 1, "name", "accountNumber", "balance",
                "balanceDate");
        type("LoanClosureCredential", "finance", "Loan Closure (No Dues) Certificate", 10, "name", "loanNumber", "loanType",
                "closureDate");
        type("InterestCredential", "finance", "Interest Certificate", 2, "name", "accountNumber", "financialYear",
                "interestPaid");

        type("CitizenIdCredential", "government", "Citizen Identity Certificate", 10, "name", "idNumber", "dateOfBirth",
                "district");
        type("IncomeCredential", "government", "Income Certificate", 1, "name", "certificateNumber", "annualIncome",
                "incomeYear");
        type("ResidenceCredential", "government", "Residence Certificate", 5, "name", "certificateNumber", "address",
                "residentSince");
        type("BirthCredential", "government", "Birth Certificate", 50, "name", "certificateNumber", "dateOfBirth",
                "placeOfBirth");
    }

    private CredentialCatalog() {
    }

    private static void field(String id, String label, String kind, String example) {
        FIELDS.put(id, new Field(id, label, kind, example, List.of()));
    }

    private static void choice(String id, String label, String... options) {
        FIELDS.put(id, new Field(id, label, "choice", options[0], List.of(options)));
    }

    private static void type(String id, String domain, String title, int validYears, String... fields) {
        for (String f : fields) {
            if (!FIELDS.containsKey(f)) {
                throw new IllegalStateException("undefined field " + f);
            }
        }
        TYPES.put(id, new Type(id, domain, title, validYears, List.of(fields)));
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

    public static Field field(String id) {
        return FIELDS.get(id);
    }

    public static String label(String field) {
        Field f = FIELDS.get(field);
        return f == null ? field : f.label();
    }

    /** Position of a field in the given type, for a stable drawing order. */
    public static int order(String type, String field) {
        Type t = TYPES.get(type);
        int k = t == null ? -1 : t.fields().indexOf(field);
        return k < 0 ? 99 : k;
    }

    // ---------------------------------------------------------------- checks before signing

    /** Checks all values of one certificate. Throws with a message for the form when a value is wrong. */
    public static void validate(Type t, Map<String, String> claims) {
        t.fields().forEach(f -> validate(FIELDS.get(f), claims.get(f)));
        ordered(claims, "admissionDate", "dischargeDate");
    }

    private static void ordered(Map<String, String> c, String first, String second) {
        if (c.containsKey(first) && c.containsKey(second)
                && LocalDate.parse(c.get(second)).isBefore(LocalDate.parse(c.get(first)))) {
            throw new IllegalArgumentException(label(second) + " cannot be before " + label(first).toLowerCase() + ".");
        }
    }

    private static void validate(Field f, String v) {
        String problem = switch (f.kind()) {
            case "name" -> v.matches("[\\p{L}\\p{M}][\\p{L}\\p{M} .'-]*") ? null : "should contain letters only";
            case "id" -> ID.matcher(v).matches() ? null : "should be 3 to 40 letters and digits";
            case "year" -> year(v);
            case "pastDate" -> pastDate(v);
            case "percent" -> number(v, 0, 100, "should be between 0 and 100");
            case "cgpa" -> number(v, 0, 10, "should be between 0 and 10");
            case "amount" -> v.matches("\\d{1,12}(\\.\\d{1,2})?") ? null : "should be an amount in digits only";
            case "financialYear" -> financialYear(v);
            case "choice" -> f.options().contains(v) ? null : "should be one of: " + String.join(", ", f.options());
            default -> null;
        };
        if (problem != null) {
            throw new IllegalArgumentException(f.label() + " " + problem + " (example: " + f.example() + ").");
        }
    }

    private static String year(String v) {
        return v.matches("\\d{4}") && Integer.parseInt(v) >= 1950 && Integer.parseInt(v) <= LocalDate.now().getYear() + 1
                ? null
                : "should be a year from 1950 to " + (LocalDate.now().getYear() + 1);
    }

    private static String pastDate(String v) {
        try {
            LocalDate d = LocalDate.parse(v);
            return d.isAfter(LocalDate.now()) ? "cannot be in the future"
                    : d.getYear() < 1900 ? "should be after 1900" : null;
        } catch (DateTimeParseException e) {
            return "should be a real date, written as year-month-day";
        }
    }

    private static String financialYear(String v) {
        return v.matches("\\d{4}-\\d{2}")
                && (Integer.parseInt(v.substring(0, 4)) + 1) % 100 == Integer.parseInt(v.substring(5)) ? null
                        : "should be two years in a row";
    }

    private static String number(String v, double min, double max, String message) {
        return v.matches("\\d{1,3}(\\.\\d{1,2})?") && Double.parseDouble(v) >= min && Double.parseDouble(v) <= max ? null
                : message;
    }
}
