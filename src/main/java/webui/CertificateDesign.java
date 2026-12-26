package webui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

import webui.CertificateArt.Face;

/**
 * The layout of each certificate type, in the general style such documents have: a degree with a woven
 * border and gold seal, a marks memo with a result table, a bank letter, a hospital form, a government
 * certificate. The emblems, stamps and signatures are invented and every picture is marked as a sample.
 *
 * <p>Only signed values are printed as facts about the holder. The same credential always gives the same
 * pixels, because {@link CertificateImage#compare} needs that to find an edited picture.
 */
final class CertificateDesign {

    private static final Color INK = new Color(0x23262d);
    private static final Color SOFT = new Color(0x5c6068);
    private static final Color SAMPLE_RED = new Color(0xa3262e);
    private static final String[] MONTHS = { "January", "February", "March", "April", "May", "June", "July", "August",
            "September", "October", "November", "December" };

    private static final int LEFT = 0, CENTER = 1, RIGHT = 2;

    private final JSONObject vc;
    private final JSONObject claims;
    private final String type;
    private final String domain;
    private final String org;
    private final boolean landscape;
    private final BufferedImage img;
    private final Graphics2D g;
    private final int w;
    /** Height above the security strip. */
    private final int h;
    private final Map<String, Rectangle> boxes = new LinkedHashMap<>();
    private Color dark, light, paper;

    private CertificateDesign(JSONObject vc) {
        this.vc = vc;
        claims = vc.getJSONObject("credentialSubject");
        String did = vc.optString("issuer");
        String[] parts = did.split(":");
        domain = did.startsWith("did:ppssi:") && parts.length > 2 ? parts[2] : "";
        org = CertificateImage.issuerName(did);
        // a type drawn with its own layout must have exactly the fields that layout prints
        String t = typeOf(vc);
        CredentialCatalog.Type known = CredentialCatalog.get(t);
        type = known != null && new LinkedHashSet<>(known.fields()).equals(claims.keySet()) ? t : "";
        landscape = switch (type) {
            case "DegreeCredential", "ProvisionalCredential", "StudyConductCredential", "VaccinationCredential", "BloodGroupCredential",
                    "CitizenIdCredential" -> true;
            default -> false;
        };
        w = landscape ? CertificateImage.W : CertificateImage.H;
        h = (landscape ? CertificateImage.H : CertificateImage.W) - CertificateImage.STRIP;
        img = new BufferedImage(w, h + CertificateImage.STRIP, BufferedImage.TYPE_INT_RGB);
        g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        switch (domain) {
            case "healthcare" -> colours(0x0e5a66, 0x3aa394, 0xf8fcfb);
            case "finance" -> colours(0x14315f, 0xb88a2e, 0xfbfcfe);
            case "government" -> colours(0x23523a, 0xa8792c, 0xfafbf2);
            default -> colours(0x1f2f57, 0xb08a35, 0xfdf9ee);
        }
    }

    private void colours(int d, int l, int p) {
        dark = new Color(d);
        light = new Color(l);
        paper = new Color(p);
    }

    /** Draws the certificate for a signed credential. */
    static CertificateImage.Rendered draw(JSONObject vc) {
        CertificateDesign d = new CertificateDesign(vc);
        switch (d.type) {
            case "DegreeCredential" -> d.degree();
            case "ProvisionalCredential" -> d.provisional();
            case "StudyConductCredential" -> d.conduct();
            case "MarksMemoCredential" -> d.marksMemo();
            case "BonafideCredential" -> d.bonafide();
            case "TransferCredential" -> d.transfer();
            case "MedicalFitnessCredential" -> d.fitness();
            case "VaccinationCredential" -> d.vaccination();
            case "BloodGroupCredential" -> d.bloodGroup();
            case "DisabilityCredential" -> d.disability();
            case "DischargeCredential" -> d.discharge();
            case "BankAccountCredential" -> d.bankAccount();
            case "BalanceCredential" -> d.balance();
            case "LoanClosureCredential" -> d.loanClosure();
            case "InterestCredential" -> d.interest();
            case "CitizenIdCredential" -> d.citizenId();
            case "IncomeCredential" -> d.income();
            case "ResidenceCredential" -> d.residence();
            case "BirthCredential" -> d.birth();
            default -> d.plainForm();
        }
        d.strip();
        d.g.dispose();
        return new CertificateImage.Rendered(d.img, d.boxes);
    }

    // ------------------------------------------------------------------ education

    private void degree() {
        formalPage(30);
        landscapeHead();
        text("Degree Certificate", Face.GOTHIC.at(80), mix(dark, 0.1), w / 2.0, 402, CENTER);
        text("This is to certify that", Face.ITALIC.at(30), INK, w / 2.0, 456, CENTER);
        nameLine(540);
        prose().t("bearing Roll Number ").f("rollNumber").t(", having completed the prescribed course of study and passed the"
                + " required examinations, has been awarded the degree of").lines(2).draw(290, 606, 1020, 29, 38, true);
        field("degree", Face.CAPS.at(claims.optString("degree").length() > 40 ? 42 : 48), dark, w / 2.0, 706, CENTER, 1100);
        prose().t("in the year ").f("graduationYear").draw(290, 752, 1020, 29, 38, true);
        CertificateArt.goldSeal(g, w / 2.0, 838, 66, domain, org.toUpperCase(), new Color(0x8c1f2f));
        sign(335, 868, 300, "Registrar");
        sign(w - 335, 868, 300, "Vice-Chancellor");
        landscapeFoot();
    }

    private void provisional() {
        colours(0x6a1d2c, 0xb08a35, 0xfdf8f0);
        formalPage(24);
        landscapeHead();
        plaque("Provisional Certificate", 392, 46);
        text("This is to certify that", Face.ITALIC.at(30), INK, w / 2.0, 466, CENTER);
        nameLine(548);
        prose().t("bearing Roll Number ").f("rollNumber").t(", has completed the ").f("programme")
                .t(" programme of this institution in the year ").f("completionYear")
                .t(". This provisional certificate is issued for use until the original certificate is awarded.")
                .lines(4).draw(270, 622, 1060, 31, 45, true);
        CertificateArt.roundStamp(g, w / 2.0, 846, 78, org.toUpperCase(), "PROVISIONAL", issued(), new Color(0x5a2a86), -0.16);
        sign(335, 868, 300, "Controller of Examinations");
        sign(w - 335, 868, 300, "Principal");
        landscapeFoot();
    }

    private void conduct() {
        colours(0x1f4b3b, 0xb08a35, 0xfbfaef);
        formalPage(24);
        landscapeHead();
        text("Study and Conduct Certificate", Face.SCRIPT.at(76), dark, w / 2.0, 402, CENTER);
        text("This is to certify that", Face.ITALIC.at(30), INK, w / 2.0, 466, CENTER);
        nameLine(548);
        prose().t("bearing Roll Number ").f("rollNumber").t(", was a student of this institution during the period ").f("studyPeriod")
                .t(". According to our records, the student's conduct and character during this period were ").f("conduct").t(".")
                .lines(4).draw(270, 622, 1060, 31, 45, true);
        CertificateArt.roundStamp(g, w / 2.0, 846, 78, org.toUpperCase(), "OFFICE SEAL", issued(), new Color(0x23418f), 0.12);
        sign(335, 868, 300, "Head of the Department");
        sign(w - 335, 868, 300, "Principal");
        landscapeFoot();
    }

    private void marksMemo() {
        formalPage(20);
        double y = portraitHead();
        plaque("Consolidated Marks Memo", y + 62, 38);
        refRow(y + 142, "Memo No.");
        y = form(110, y + 200, w - 220, false, "name", "rollNumber", "programme");
        y = table(110, y + 34, w - 220, 74, "Particulars", "Result", "cgpa", "percentage", "examResult");
        prose().t("This memo shows the consolidated result of the programme. CGPA is on a scale of 10.")
                .draw(110, y + 48, w - 220, 24, 32, false);
        CertificateArt.roundStamp(g, w / 2.0, 1210, 92, org.toUpperCase(), "EXAMINATIONS", issued(), new Color(0x23418f), -0.14);
        sign(w - 285, 1235, 320, "Controller of Examinations");
        portraitFoot();
    }

    private void bonafide() {
        formalPage(20);
        double y = portraitHead();
        refRow(y + 50, "Ref. No.");
        underlined("Bonafide Certificate", y + 160, 52);
        prose().t("This is to certify that ").f("name").t(", bearing Roll Number ").f("rollNumber")
                .t(", is a bonafide student of this institution. The student was admitted to the ").f("programme")
                .t(" programme in the academic year ").f("admissionYear").t(" and is on the rolls of the institution on the date of this certificate.")
                .lines(5).draw(120, y + 270, w - 240, 35, 60, false);
        prose().t("This certificate is issued at the request of the student, for the purpose of producing it wherever it is required.")
                .draw(120, y + 610, w - 240, 35, 60, false);
        CertificateArt.roundStamp(g, w / 2.0, 1200, 96, org.toUpperCase(), "OFFICE SEAL", issued(), new Color(0x5a2a86), -0.18);
        sign(w - 285, 1235, 320, "Principal");
        portraitFoot();
    }

    private void transfer() {
        colours(0x4a2f1b, 0xa8792c, 0xfdf8ea);
        formalPage(20);
        double y = portraitHead();
        plaque("Transfer Certificate", y + 62, 40);
        refRow(y + 142, "T.C. No.");
        y = form(110, y + 220, w - 220, true, "name", "rollNumber", "programme", "leavingDate");
        prose().t("Certified that the above details are as recorded in the admission register of this institution, and that the student has left"
                + " the institution on the date shown.").draw(110, y + 60, w - 220, 31, 50, false);
        CertificateArt.roundStamp(g, w / 2.0, 1200, 96, org.toUpperCase(), "OFFICE SEAL", issued(), new Color(0x23418f), 0.14);
        sign(w - 285, 1235, 320, "Principal");
        portraitFoot();
    }

    // ------------------------------------------------------------------ healthcare

    private void fitness() {
        double y = clinicPage();
        refRow(y + 20, "Ref. No.");
        bar("Medical Fitness Certificate", y + 62);
        prose().t("This is to certify that ").f("name").t(", Patient ID ").f("patientId")
                .t(", was examined at this hospital. The finding of the examination is recorded below.")
                .lines(3).draw(100, y + 210, w - 200, 34, 56, false);
        y = table(100, y + 390, w - 200, 86, "Examination", "Finding", "bloodGroup", "fitness");
        prose().t("This certificate is based on the condition of the person on the date of examination.")
                .draw(100, y + 60, w - 200, 27, 38, false);
        CertificateArt.roundStamp(g, w / 2.0, 1200, 96, org.toUpperCase(), "MEDICAL OFFICER", issued(), new Color(0x5a2a86), -0.16);
        sign(w - 285, 1235, 320, "Medical Officer");
        portraitFoot();
    }

    private void vaccination() {
        double y = clinicPage();
        bar("Vaccination Certificate", y + 6);
        double top = y + 108, mid = w / 2.0;
        panel(80, top, mid - 100, 350, "Beneficiary");
        stacked("name", 116, top + 110, mid - 176, 40);
        stacked("patientId", 116, top + 222, mid - 176, 34);
        panel(mid + 20, top, mid - 100, 350, "Vaccination details");
        stacked("vaccine", mid + 56, top + 110, mid - 176, 40);
        stacked("dose", mid + 56, top + 222, 250, 34);
        stacked("vaccinationDate", mid + 330, top + 222, 340, 34);
        CertificateArt.roundStamp(g, w / 2.0, 805, 88, org.toUpperCase(), "VACCINATED", "", new Color(0x1b6b4a), -0.14);
        sign(w - 330, 868, 320, "Vaccination Officer");
        qr(90, 712, 4);
        landscapeFoot();
    }

    private void bloodGroup() {
        double y = clinicPage();
        bar("Blood Group Certificate", y + 6);
        CertificateArt.drop(g, w - 380, y + 325, 140);
        field("bloodGroup", Face.SANS_BOLD.at(120), Color.WHITE, w - 380, y + 390, CENTER, 230);
        text("Blood group", Face.SANS.at(24), SOFT, w - 380, y + 530, CENTER);
        stacked("name", 110, y + 185, 850, 60);
        stacked("patientId", 110, y + 315, 850, 42);
        prose().t("The blood group shown here was determined at this hospital by laboratory test. Confirm it again by cross-matching"
                + " before any transfusion.").draw(110, y + 410, 830, 27, 38, false);
        CertificateArt.roundStamp(g, 800, 830, 80, org.toUpperCase(), "LABORATORY", issued(), new Color(0x5a2a86), -0.14);
        sign(w - 380, 868, 320, "Pathologist");
        qr(90, 712, 4);
        landscapeFoot();
    }

    private void disability() {
        double y = clinicPage();
        refRow(y + 20, "Certificate No.");
        bar("Disability Certificate", y + 62);
        CertificateArt.portrait(g, w - 300, y + 178, 200, 244, dark);
        text("Photo (not part of the demo)", Face.SANS.at(15), SOFT, w - 200, y + 444, CENTER);
        stacked("name", 100, y + 224, 640, 46);
        stacked("patientId", 100, y + 344, 640, 36);
        prose().t("This is to certify that the person named above was examined by the medical board of this hospital, with the following finding.")
                .draw(100, y + 500, w - 200, 32, 50, false);
        y = table(100, y + 580, w - 200, 86, "Assessment", "Finding", "disabilityType", "disabilityPercent");
        CertificateArt.roundStamp(g, w / 2.0, 1205, 92, org.toUpperCase(), "MEDICAL BOARD", issued(), new Color(0x5a2a86), 0.13);
        sign(w - 285, 1235, 320, "Chairperson, Medical Board");
        portraitFoot();
    }

    private void discharge() {
        double y = clinicPage();
        refRow(y + 20, "Ref. No.");
        bar("Discharge Certificate", y + 62);
        y = table(100, y + 170, w - 200, 82, "Patient details", "", "name", "patientId", "admissionDate", "dischargeDate");
        prose().t("This is to certify that the patient named above was admitted to this hospital for treatment and was discharged on the date"
                + " shown. The patient is advised to come for review as directed by the treating doctor.")
                .draw(100, y + 74, w - 200, 32, 52, false);
        CertificateArt.roundStamp(g, w / 2.0, 1200, 96, org.toUpperCase(), "DISCHARGED", issued(), new Color(0x23418f), -0.16);
        sign(w - 285, 1235, 320, "Medical Superintendent");
        portraitFoot();
    }

    // ------------------------------------------------------------------ finance

    private void bankAccount() {
        double y = bankPage("Bank Account Certificate");
        prose().t("This is to certify that ").f("name").t(" maintains an account with our bank. The details of the account, as per our records,"
                + " are given below.").lines(2).draw(100, y, w - 200, 32, 52, false);
        y = table(100, y + 110, w - 200, 80, "Particulars", "Details", "accountNumber", "accountType", "annualIncome");
        prose().t("The annual income is as declared by the customer and recorded by the bank. This certificate is issued at the request of the customer,"
                + " without any liability on the part of the bank or its officials.").draw(100, y + 74, w - 200, 28, 44, false);
        bankSign("ACCOUNTS");
    }

    private void balance() {
        double y = bankPage("Account Balance Certificate");
        prose().t("This is to certify that ").f("name").t(" holds account number ").f("accountNumber")
                .t(" with our bank. The balance in this account at the close of business on ").f("balanceDate").t(" was:")
                .lines(3).draw(100, y, w - 200, 32, 52, false);
        double top = y + 170;
        card(100, top, w - 200, 170);
        field("balance", Face.BOLD.at(66), dark, w / 2.0, top + 84, CENTER, w - 280);
        words("balance", w / 2.0, top + 134, w - 260);
        prose().t("This certificate is issued at the request of the customer, without any liability on the part of the bank or its officials.")
                .draw(100, top + 250, w - 200, 28, 44, false);
        bankSign("ACCOUNTS");
    }

    private void loanClosure() {
        double y = bankPage("Loan Closure Certificate");
        text("(No Dues Certificate)", Face.ITALIC.at(28), SOFT, w / 2.0, y - 42, CENTER);
        prose().t("This is to certify that the loan account of ").f("name").t(", with the details given below, has been repaid in full and closed in"
                + " our books.").lines(2).draw(100, y + 20, w - 200, 32, 52, false);
        y = table(100, y + 130, w - 200, 80, "Particulars", "Details", "loanNumber", "loanType", "closureDate");
        prose().t("No amount is due to the bank under this loan account as on the date of closure. The bank has no further claim on the borrower"
                + " for this loan.").draw(100, y + 74, w - 200, 30, 48, false);
        CertificateArt.boxStamp(g, 545, 1205, 270, "NO DUES", "Loan account closed", new Color(0x1b6b4a), -0.12);
        sign(w - 270, 1235, 320, "Branch Manager");
        portraitFoot();
    }

    private void interest() {
        double y = bankPage("Interest Certificate");
        prose().t("This is to certify that the interest shown below was credited to the account of ").f("name")
                .t(" during the financial year.").lines(2).draw(100, y, w - 200, 32, 52, false);
        y = table(100, y + 110, w - 200, 80, "Particulars", "Details", "accountNumber", "financialYear", "interestPaid");
        words("interestPaid", w / 2.0, y + 50, w - 220);
        prose().t("This certificate is issued for income tax purposes, at the request of the customer.").draw(100, y + 120, w - 200, 30, 48, false);
        bankSign("ACCOUNTS");
    }

    // ------------------------------------------------------------------ government

    private void citizenId() {
        colours(0x23405f, 0xa8792c, 0xf7faf6);
        paper();
        CertificateArt.watermark(g, domain, w / 2.0 + 80, 560, 300, dark);
        CertificateArt.rosette(g, w - 240, 620, 260, 18, 9, CertificateArt.alpha(light, 60), 1f);
        g.setPaint(new GradientPaint(0, 0, dark, w, 0, mix(dark, 0.28)));
        g.fill(new Rectangle2D.Double(0, 0, w, 190));
        g.setColor(light);
        g.fill(new Rectangle2D.Double(0, 190, w, 8));
        CertificateArt.emblem(g, domain, 140, 95, 76, mix(dark, 0.18), new Color(0xe9cf8d));
        text(org.toUpperCase(), Face.CAPS.at(46, 0.02), Color.WHITE, 250, 92, LEFT, w - 340);
        text("Citizen Identity Certificate", Face.BODY.at(34), new Color(0xe9cf8d), 250, 142, LEFT);
        CertificateArt.portrait(g, 110, 262, 330, 410, dark);
        text("Photo (not part of the demo)", Face.SANS.at(19), SOFT, 275, 704, CENTER);
        stacked("name", 510, 318, 720, 64);
        stacked("dateOfBirth", 510, 448, 380, 40);
        stacked("district", 930, 448, 360, 40);
        text("ID number", Face.SANS.at(23), SOFT, 510, 548, LEFT);
        field("idNumber", Face.SANS_BOLD.at(72, 0.05), dark, 510, 622, LEFT, 760);
        qr(w - 286, 262, 5);
        g.setColor(CertificateArt.alpha(dark, 90));
        g.setStroke(new BasicStroke(1.5f));
        g.draw(new Line2D.Double(110, 742, w - 110, 742));
        CertificateArt.roundStamp(g, 800, 840, 82, org.toUpperCase(), "IDENTITY CELL", issued(), new Color(0x5a2a86), -0.14);
        sign(w - 330, 868, 320, "Issuing Authority");
        text("Date of issue", Face.SANS.at(21), SOFT, 110, 800, LEFT);
        text(issued(), Face.BOLD.at(30), INK, 110, 834, LEFT);
        text("Valid until", Face.SANS.at(21), SOFT, 380, 800, LEFT);
        text(day(vc.optString("expirationDate")), Face.BOLD.at(30), INK, 380, 834, LEFT);
        landscapeFoot();
    }

    private void income() {
        double y = officePage("Income Certificate");
        prose().t("This is to certify that the annual income of ").f("name").t(" from all sources for the year ").f("incomeYear")
                .t(", as verified by this office, is:").lines(2).draw(120, y, w - 240, 34, 58, false);
        double top = y + 118;
        card(120, top, w - 240, 170);
        field("annualIncome", Face.BOLD.at(66), dark, w / 2.0, top + 84, CENTER, w - 320);
        words("annualIncome", w / 2.0, top + 134, w - 290);
        prose().t("This certificate is issued on the basis of the enquiry report and the records produced before this office.")
                .draw(120, top + 250, w - 240, 32, 52, false);
        officeSign("Revenue Officer");
    }

    private void residence() {
        double y = officePage("Residence Certificate");
        prose().t("This is to certify that ").f("name").t(" is a resident of the address given below, and has been residing there since the year ")
                .f("residentSince").t(", as verified by this office.").lines(3).draw(120, y, w - 240, 34, 58, false);
        y = table(120, y + 180, w - 240, 110, null, null, "address");
        prose().t("This certificate is issued on the basis of the enquiry report and the records produced before this office.")
                .draw(120, y + 80, w - 240, 32, 52, false);
        officeSign("Revenue Officer");
    }

    private void birth() {
        colours(0x7a3a1d, 0xa8792c, 0xfefaee);
        double y = officePage("Birth Certificate");
        prose().t("This is to certify that the following information has been taken from the original record of birth in the register kept by this office.")
                .draw(120, y - 6, w - 240, 30, 48, false);
        y = form(120, y + 124, w - 240, true, "name", "dateOfBirth", "placeOfBirth");
        prose().t("Date of registration and other particulars are as entered in the register. Any correction made to this certificate by hand"
                + " makes it invalid.").draw(120, y + 60, w - 240, 28, 44, false);
        officeSign("Registrar of Births");
    }

    /** Any other credential: all its values in one table. */
    private void plainForm() {
        formalPage(20);
        double y = portraitHead();
        plaque(CredentialCatalog.title(typeOf(vc)), y + 62, 40);
        refRow(y + 142, "Ref. No.");
        String t = typeOf(vc);
        String[] all = claims.keySet().stream()
                .sorted(java.util.Comparator.comparingInt((String k) -> CredentialCatalog.order(t, k)).thenComparing(k -> k)).toArray(String[]::new);
        table(110, y + 190, w - 220, Math.min(74, 700.0 / Math.max(1, all.length)), null, null, all);
        CertificateArt.roundStamp(g, w / 2.0, 1210, 92, org.toUpperCase(), "OFFICE SEAL", issued(), new Color(0x23418f), -0.14);
        sign(w - 285, 1235, 320, "Authorised Signatory");
        portraitFoot();
    }

    // ------------------------------------------------------------------ pages and headings

    private void paper() {
        g.setPaint(new GradientPaint(0, 0, paper, w, h, mix(paper, light, 0.05)));
        g.fillRect(0, 0, w, h);
        CertificateArt.waves(g, w, h, CertificateArt.alpha(light, 34));
    }

    /** Paper with a woven border: degrees, memos and government certificates. */
    private void formalPage(int band) {
        paper();
        double cy = landscape ? h / 2.0 + 60 : h / 2.0 + 40;
        CertificateArt.rosette(g, w / 2.0, cy, landscape ? 330 : 400, 24, 12, CertificateArt.alpha(light, 40), 1f);
        CertificateArt.watermark(g, domain, w / 2.0, cy, landscape ? 230 : 270, dark);
        CertificateArt.wovenBorder(g, 34, 34, w - 68, h - 62, band, dark, light, paper);
    }

    private void landscapeHead() {
        CertificateArt.emblem(g, domain, w / 2.0, 158, 66, dark, light);
        text(org.toUpperCase(), Face.CAPS.at(48, 0.03), dark, w / 2.0, 284, CENTER, 1000);
        text(issuerLine(), Face.ITALIC.at(22), SOFT, w / 2.0, 316, CENTER, 1000);
        text("Serial No.", Face.SANS.at(17), SOFT, 124, 128, LEFT);
        text(serial(), Face.SANS_BOLD.at(24, 0.04), dark, 124, 156, LEFT);
        text("Date of issue", Face.SANS.at(17), SOFT, 124, 194, LEFT);
        text(issued(), Face.SANS_BOLD.at(20), dark, 124, 220, LEFT);
        qr(w - 253, 108, 3);
    }

    private double portraitHead() {
        CertificateArt.emblem(g, domain, w / 2.0, 158, 64, dark, light);
        text(org.toUpperCase(), Face.CAPS.at(44, 0.02), dark, w / 2.0, 278, CENTER, w - 220);
        text(issuerLine(), Face.ITALIC.at(22), SOFT, w / 2.0, 310, CENTER, w - 220);
        divider(w / 2.0, 336, w - 240);
        return 336;
    }

    private double officePage(String title) {
        formalPage(20);
        double y = portraitHead();
        text("Certificate No.", Face.SANS.at(19), SOFT, 120, y + 52, LEFT);
        field("certificateNumber", Face.SANS_BOLD.at(26), dark, 250, y + 53, LEFT, 420);
        text("Date: " + issued(), Face.BODY.at(26), INK, w - 120, y + 53, RIGHT);
        underlined(title, y + 160, 54);
        return y + 262;
    }

    private void officeSign(String role) {
        CertificateArt.roundStamp(g, w / 2.0, 1200, 96, org.toUpperCase(), "OFFICE SEAL", issued(), new Color(0x23418f), -0.15);
        sign(w - 285, 1235, 320, role);
        portraitFoot();
    }

    /** White page with a coloured heading: hospitals. */
    private double clinicPage() {
        paper();
        CertificateArt.watermark(g, domain, w / 2.0, h / 2.0 + 60, landscape ? 260 : 330, dark);
        g.setPaint(new GradientPaint(0, 0, dark, w, 0, light));
        g.fill(new Rectangle2D.Double(0, 0, w, 20));
        Path2D sweep = new Path2D.Double();
        sweep.moveTo(w, 20);
        sweep.lineTo(w * 0.62, 20);
        sweep.curveTo(w * 0.8, 40, w * 0.92, 90, w, 170);
        sweep.closePath();
        g.setColor(CertificateArt.alpha(light, 45));
        g.fill(sweep);
        CertificateArt.emblem(g, domain, 150, 116, 68, dark, light);
        text(org.toUpperCase(), Face.CAPS.at(44, 0.01), dark, 244, 112, LEFT, w - 344);
        text(issuerLine(), Face.SANS.at(20), SOFT, 246, 146, LEFT, w - 346);
        g.setColor(dark);
        g.fill(new Rectangle2D.Double(80, 204, w - 160, 3));
        g.setColor(light);
        g.fill(new Rectangle2D.Double(80, 210, w - 160, 1.5));
        return 232;
    }

    /** A letter on bank paper. Returns where the text starts. */
    private double bankPage(String title) {
        paper();
        CertificateArt.watermark(g, domain, w / 2.0, h / 2.0 + 60, 320, dark);
        g.setPaint(new GradientPaint(0, 0, dark, w, 0, mix(dark, 0.22)));
        g.fill(new Rectangle2D.Double(0, 0, w, 170));
        java.awt.Shape clip = g.getClip();
        g.clip(new Rectangle2D.Double(0, 0, w, 170));
        CertificateArt.rosette(g, w - 110, 85, 190, 20, 8, CertificateArt.alpha(Color.WHITE, 38), 1f);
        g.setClip(clip);
        g.setColor(light);
        g.fill(new Rectangle2D.Double(0, 170, w, 7));
        CertificateArt.emblem(g, domain, 134, 86, 66, mix(dark, 0.12), new Color(0xe6c878));
        text(org.toUpperCase(), Face.CAPS.at(44, 0.02), Color.WHITE, 226, 88, LEFT, w - 300);
        text(issuerLine(), Face.SANS.at(20), new Color(0xe6d9b4), 228, 124, LEFT, w - 300);
        refRow(238, "Ref. No.");
        text("TO WHOMSOEVER IT MAY CONCERN", Face.BOLD.at(25, 0.08), SOFT, w / 2.0, 316, CENTER);
        underlined(title, 384, 48);
        return 484;
    }

    private void bankSign(String stamp) {
        CertificateArt.boxStamp(g, 545, 1205, 260, stamp, issued(), new Color(0x5a2a86), -0.1);
        text("For " + org, Face.BOLD.at(25), dark, w - 270, 1128, CENTER, 340);
        sign(w - 270, 1235, 320, "Authorised Signatory");
        portraitFoot();
    }

    // ------------------------------------------------------------------ parts of a page

    private String issuerLine() {
        String d = domain.isEmpty() ? "" : Character.toUpperCase(domain.charAt(0)) + domain.substring(1) + " domain  \u2022  ";
        return d + vc.optString("issuer");
    }

    private String serial() {
        String id = vc.optString("id");
        String s = id.substring(id.lastIndexOf(':') + 1).toUpperCase();
        return s.substring(0, Math.min(13, s.length()));
    }

    private String issued() {
        return day(vc.optString("issuanceDate"));
    }

    private void refRow(double y, String label) {
        double m = landscape ? 124 : "finance".equals(domain) || "healthcare".equals(domain) ? 100 : 110;
        text(label + " " + serial(), Face.BODY.at(26), INK, m, y, LEFT);
        text("Date: " + issued(), Face.BODY.at(26), INK, w - m, y, RIGHT);
    }

    /** The holder's name in script on a fading line. */
    private void nameLine(double baseline) {
        field("name", Face.NAME.at(84), dark, w / 2.0, baseline, CENTER, 1000);
        divider(w / 2.0, baseline + 26, 760);
    }

    private void divider(double cx, double y, double width) {
        Color none = CertificateArt.alpha(light, 0);
        g.setStroke(new BasicStroke(2f));
        g.setPaint(new GradientPaint((float) (cx - width / 2), 0, none, (float) cx - 14, 0, light));
        g.draw(new Line2D.Double(cx - width / 2, y, cx - 14, y));
        g.setPaint(new GradientPaint((float) cx + 14, 0, light, (float) (cx + width / 2), 0, none));
        g.draw(new Line2D.Double(cx + 14, y, cx + width / 2, y));
        Path2D d = new Path2D.Double();
        d.moveTo(cx - 9, y);
        d.lineTo(cx, y - 6);
        d.lineTo(cx + 9, y);
        d.lineTo(cx, y + 6);
        d.closePath();
        g.setColor(light);
        g.fill(d);
    }

    /** The title on a dark plate with notched ends. */
    private void plaque(String title, double cy, double size) {
        Font f = fit(title.toUpperCase(), Face.CAPS.at(size, 0.05), w - 340);
        double half = CertificateArt.width(g, title.toUpperCase(), f) / 2 + 60, tall = size * 0.86;
        for (int i = 0; i < 2; i++) {
            double in = i * 7;
            Path2D p = new Path2D.Double();
            p.moveTo(-half + in, -tall + in);
            p.lineTo(half - in, -tall + in);
            p.lineTo(half - 24 - in, 0);
            p.lineTo(half - in, tall - in);
            p.lineTo(-half + in, tall - in);
            p.lineTo(-half + 24 + in, 0);
            p.closePath();
            p.transform(java.awt.geom.AffineTransform.getTranslateInstance(w / 2.0, cy));
            if (i == 0) {
                g.setColor(dark);
                g.fill(p);
            } else {
                g.setColor(mix(light, 0.3));
                g.setStroke(new BasicStroke(1.5f));
                g.draw(p);
            }
        }
        text(title.toUpperCase(), f, new Color(0xfff8e4), w / 2.0, cy + size * 0.33, CENTER);
    }

    private void underlined(String title, double baseline, double size) {
        String t = title.toUpperCase();
        Font f = fit(t, Face.CAPS.at(size * 0.86, 0.05), w - 260);
        text(t, f, dark, w / 2.0, baseline, CENTER);
        double half = CertificateArt.width(g, t, f) / 2;
        g.setColor(light);
        g.fill(new Rectangle2D.Double(w / 2.0 - half, baseline + 14, 2 * half, 3));
        g.fill(new Rectangle2D.Double(w / 2.0 - half, baseline + 20, 2 * half, 1.2));
    }

    /** The title in a full-width coloured bar: hospital documents. */
    private void bar(String title, double top) {
        g.setPaint(new GradientPaint(80, 0, dark, w - 80, 0, mix(dark, light, 0.75)));
        g.fill(new RoundRectangle2D.Double(80, top, w - 160, 74, 12, 12));
        text(title.toUpperCase(), Face.SANS_BOLD.at(36, 0.08), Color.WHITE, w / 2.0, top + 49, CENTER);
    }

    private void card(double x, double y, double width, double height) {
        RoundRectangle2D r = new RoundRectangle2D.Double(x, y, width, height, 14, 14);
        g.setColor(mix(paper, light, 0.12));
        g.fill(r);
        g.setColor(light);
        g.setStroke(new BasicStroke(2f));
        g.draw(r);
        g.setStroke(new BasicStroke(0.9f));
        g.draw(new RoundRectangle2D.Double(x + 7, y + 7, width - 14, height - 14, 9, 9));
    }

    private void panel(double x, double y, double width, double height, String title) {
        RoundRectangle2D r = new RoundRectangle2D.Double(x, y, width, height, 14, 14);
        g.setColor(new Color(255, 255, 255, 190));
        g.fill(r);
        java.awt.Shape clip = g.getClip();
        g.clip(r);
        g.setColor(mix(paper, light, 0.24));
        g.fill(new Rectangle2D.Double(x, y, width, 54));
        g.setClip(clip);
        g.setColor(mix(paper, dark, 0.45));
        g.setStroke(new BasicStroke(1.6f));
        g.draw(r);
        text(title, Face.SANS_BOLD.at(26), dark, x + 36, y + 37, LEFT);
    }

    /** A small label with the value under it. */
    private void stacked(String f, double x, double labelBase, double max, double size) {
        text(label(f), Face.SANS.at(Math.max(20, size * 0.4)), SOFT, x, labelBase - 14, LEFT);
        field(f, Face.BOLD.at(size), INK, x, labelBase + size * 0.72, LEFT, max);
    }

    /** Rows of "label : value" on dotted lines, as in a filled form. */
    private double form(double x, double y, double width, boolean numbered, String... fields) {
        double at = x + width * 0.42, row = numbered ? 82 : 62;
        for (int i = 0; i < fields.length; i++) {
            double base = y + 34 + i * row;
            text((numbered ? i + 1 + ".  " : "") + label(fields[i]), Face.BODY.at(numbered ? 31 : 29), INK, x, base, LEFT, width * 0.4);
            text(":", Face.BODY.at(31), INK, at - 22, base, LEFT);
            g.setColor(CertificateArt.alpha(dark, 150));
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[] { 1.5f, 6f }, 0f));
            g.draw(new Line2D.Double(at, base + 12, x + width, base + 12));
            field(fields[i], Face.BOLD.at(numbered ? 35 : 32), dark, at + 8, base, LEFT, x + width - at - 8);
        }
        return y + fields.length * row;
    }

    /** A ruled table of labels and values. Pass null headings for a table without a heading row. */
    private double table(double x, double y, double width, double row, String head1, String head2, String... fields) {
        double split = x + width * 0.42, top = y;
        if (head1 != null) {
            g.setColor(dark);
            g.fill(new Rectangle2D.Double(x, y, width, 56));
            text(head1, Face.SANS_BOLD.at(25), Color.WHITE, x + 26, y + 37, LEFT);
            text(head2, Face.SANS_BOLD.at(25), Color.WHITE, split + 26, y + 37, LEFT);
            y += 56;
        }
        double size = Math.min(35, row * 0.45);
        for (int i = 0; i < fields.length; i++) {
            g.setColor(i % 2 == 0 ? new Color(255, 255, 255, 170) : CertificateArt.alpha(light, 30));
            g.fill(new Rectangle2D.Double(x, y, width, row));
            text(label(fields[i]), Face.BODY.at(size * 0.88), INK, x + 26, y + row / 2 + size * 0.28, LEFT, width * 0.42 - 40);
            field(fields[i], Face.BOLD.at(size), dark, split + 26, y + row / 2 + size * 0.3, LEFT, x + width - split - 46);
            y += row;
            g.setColor(CertificateArt.alpha(dark, 110));
            g.setStroke(new BasicStroke(1.2f));
            g.draw(new Line2D.Double(x, y, x + width, y));
        }
        g.setColor(dark);
        g.setStroke(new BasicStroke(2.2f));
        g.draw(new Rectangle2D.Double(x, top, width, y - top));
        g.setStroke(new BasicStroke(1.2f));
        g.draw(new Line2D.Double(split, head1 == null ? top : top + 56, split, y));
        return y;
    }

    private void sign(double cx, double line, double width, String role) {
        CertificateArt.signature(g, vc.optString("issuer") + "|" + role, cx, line - 24, width * 0.86);
        g.setColor(INK);
        g.setStroke(new BasicStroke(1.5f));
        g.draw(new Line2D.Double(cx - width / 2, line, cx + width / 2, line));
        text(role, Face.BOLD.at(25), INK, cx, line + 29, CENTER, width + 40);
    }

    /** A QR code with the credential ID (and the issuer when it fits). */
    private void qr(double x, double y, int module) {
        String id = vc.optString("id");
        String both = id + "\n" + vc.optString("issuer");
        for (String t : new String[] { both, id }) {
            if (t.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= QrCode.MAX_BYTES) {
                QrCode.draw(g, t, (int) x, (int) y, module, mix(dark, Color.BLACK, 0.4));
                return;
            }
        }
    }

    private void landscapeFoot() {
        footLines(landscape && "education".equals(domain) || domain.isEmpty() ? 124 : 90, h - 109);
    }

    private void portraitFoot() {
        double m = "finance".equals(domain) || "healthcare".equals(domain) ? 100 : 110;
        qr(m, 1110, 4);
        text("Scan for the credential ID", Face.SANS.at(16), SOFT, m + 86, 1300, CENTER);
        g.setColor(CertificateArt.alpha(dark, 90));
        g.setStroke(new BasicStroke(1f));
        g.draw(new Line2D.Double(m, 1342, w - m, 1342));
        footLines(m, 1372);
    }

    private void footLines(double m, double y) {
        text("Credential ID: " + vc.optString("id"), Face.SANS.at(17), SOFT, m, y, LEFT);
        text("Valid until: " + day(vc.optString("expirationDate")) + "  \u2022  W3C Verifiable Credential, DisIMS signature", Face.SANS.at(17), SOFT,
                m, y + 24, LEFT);
        text("Sample, PPSSI-CDA demo", Face.SANS_BOLD.at(19), SAMPLE_RED, w - m, y, RIGHT);
        text("Not an official document", Face.SANS.at(17), SAMPLE_RED, w - m, y + 24, RIGHT);
    }

    /** The security strip. {@link CertificateImage#embed} hides the signed credential in its pixels. */
    private void strip() {
        int s = CertificateImage.STRIP;
        g.setPaint(new GradientPaint(0, h, mix(dark, Color.BLACK, 0.25), w, h + s, mix(dark, 0.2)));
        g.fillRect(0, h, w, s);
        g.setColor(light);
        g.fillRect(0, h, w, 4);
        java.awt.Shape clip = g.getClip();
        g.clipRect(0, h + 4, w, s - 4);
        CertificateArt.waves(g, w, h + s, new Color(255, 255, 255, 42));
        g.setClip(clip);
        // a padlock
        g.setColor(new Color(0xf0d998));
        g.fill(new RoundRectangle2D.Double(44, h + 44, 34, 28, 7, 7));
        g.setStroke(new BasicStroke(4.5f));
        g.draw(new java.awt.geom.Arc2D.Double(50, h + 26, 22, 34, 0, 180, java.awt.geom.Arc2D.OPEN));
        text("SECURED BY PPSSI-CDA", Face.SANS_BOLD.at(24, 0.06), Color.WHITE, 98, h + 46, LEFT);
        text("The signed credential is hidden in this strip. Any change to the picture can be found.", Face.SANS.at(18), new Color(0xe8e8e8),
                98, h + 72, LEFT);
        text("SAMPLE", Face.SANS_BOLD.at(24, 0.2), new Color(0xf0d998), w - 44, h + 58, RIGHT);
    }

    // ------------------------------------------------------------------ text

    private static Color mix(Color a, Color b, double t) {
        return CertificateArt.mix(a, b, t);
    }

    private static Color mix(Color a, double white) {
        return CertificateArt.mix(a, Color.WHITE, white);
    }

    private Font fit(String s, Font f, double max) {
        Font u = CertificateArt.usable(f, s);
        double wide = CertificateArt.width(g, s, u);
        return wide <= max ? u : u.deriveFont((float) (u.getSize2D() * max / wide));
    }

    private void text(String s, Font f, Color c, double x, double baseline, int align) {
        text(s, f, c, x, baseline, align, w);
    }

    private Rectangle text(String s, Font f, Color c, double x, double baseline, int align, double max) {
        Font u = fit(s, f, max);
        double wide = CertificateArt.width(g, s, u), left = align == LEFT ? x : align == CENTER ? x - wide / 2 : x - wide;
        g.setFont(u);
        g.setColor(c);
        g.drawString(s, (float) left, (float) baseline);
        double size = u.getSize2D();
        return new Rectangle((int) left - 6, (int) (baseline - size * 0.86), (int) Math.ceil(wide) + 12, (int) Math.ceil(size * 1.18));
    }

    /** One signed value; a value too long for its place goes on two lines. The place is kept for the photo check. */
    private void field(String f, Font font, Color c, double x, double baseline, int align, double max) {
        String v = show(f);
        Font u = CertificateArt.usable(font, v);
        if (CertificateArt.width(g, v, u) > max * 1.35 && v.contains(" ")) {
            int cut = -1;
            double best = Double.MAX_VALUE;
            for (int i = v.indexOf(' '); i > 0; i = v.indexOf(' ', i + 1)) {
                double wide = Math.max(CertificateArt.width(g, v.substring(0, i), u), CertificateArt.width(g, v.substring(i + 1), u));
                if (wide < best) {
                    best = wide;
                    cut = i;
                }
            }
            Font two = u.deriveFont((float) (u.getSize2D() * Math.min(0.72, max / best)));
            double step = two.getSize2D() * 0.56;
            Rectangle r = text(v.substring(0, cut), two, c, x, baseline - step, align, max);
            boxes.put(f, r.union(text(v.substring(cut + 1), two, c, x, baseline + step, align, max)));
            return;
        }
        boxes.put(f, text(v, font, c, x, baseline, align, max));
    }

    private void words(String amountField, double cx, double baseline, double max) {
        String t = inWords(claims.optString(amountField));
        if (!t.isEmpty()) {
            text("(" + t + ")", Face.ITALIC.at(27), INK, cx, baseline, CENTER, max);
        }
    }

    private Prose prose() {
        return new Prose();
    }

    /** A paragraph that mixes fixed words with signed values, broken into lines. */
    private final class Prose {

        private record Word(String text, boolean spaceBefore, String field) {
        }

        private final List<Word> words = new ArrayList<>();
        private boolean space;
        private int room = Integer.MAX_VALUE;

        /** The number of lines there is room for; longer text is set in smaller letters. */
        Prose lines(int n) {
            room = n;
            return this;
        }

        Prose t(String s) {
            for (String p : s.split("(?<= )|(?= )")) {
                if (p.equals(" ")) {
                    space = true;
                } else if (!p.isEmpty()) {
                    words.add(new Word(p, space, null));
                    space = false;
                }
            }
            return this;
        }

        Prose f(String field) {
            words.add(new Word(show(field), space, field));
            space = false;
            return this;
        }

        private Font font(Word word, double size) {
            return CertificateArt.usable(word.field == null ? Face.BODY.at(size) : Face.BOLD.at(size * 1.04), word.text);
        }

        private double wide(Word word, double size) {
            return CertificateArt.width(g, word.text, font(word, size));
        }

        private double widest(List<List<Word>> lines, double size) {
            return lines.stream().mapToDouble(l -> {
                double sum = 0;
                for (int i = 0; i < l.size(); i++) {
                    sum += wide(l.get(i), size) + (i > 0 && l.get(i).spaceBefore ? size * 0.27 : 0);
                }
                return sum;
            }).max().orElse(0);
        }

        /** Breaks the words into lines of the given width. */
        private List<List<Word>> layout(double width, double size) {
            double gap = size * 0.27;
            // a value stays on one line; only one that is longer than the line is split
            List<Word> all = new ArrayList<>();
            for (Word word : words) {
                String[] parts = word.field != null && wide(word, size) > width * 0.9 ? word.text.split(" ") : new String[] { word.text };
                for (int i = 0; i < parts.length; i++) {
                    all.add(new Word(parts[i], i > 0 || word.spaceBefore, word.field));
                }
            }
            List<List<Word>> lines = new ArrayList<>();
            List<Word> line = new ArrayList<>();
            double used = 0;
            for (int i = 0; i < all.size();) {
                int end = i + 1; // words without a space between them stay together, such as a value and its comma
                double unit = wide(all.get(i), size);
                while (end < all.size() && !all.get(end).spaceBefore) {
                    unit += wide(all.get(end++), size);
                }
                if (!line.isEmpty() && used + gap + unit > width) {
                    lines.add(line);
                    line = new ArrayList<>();
                    used = 0;
                }
                used += (line.isEmpty() ? 0 : gap) + unit;
                line.addAll(all.subList(i, end));
                i = end;
            }
            lines.add(line);
            return lines;
        }

        void draw(double x, double baseline, double width, double size, double leading, boolean centred) {
            double height = room * leading;
            List<List<Word>> lines = layout(width, size);
            while (size > 8 && (lines.size() * leading > height + 1 || widest(lines, size) > width + 1)) {
                size *= 0.96;
                leading *= 0.96;
                lines = layout(width, size);
            }
            double gap = size * 0.27;
            for (int n = 0; n < lines.size(); n++) {
                List<Word> l = lines.get(n);
                double sum = 0;
                int gaps = 0;
                for (int i = 0; i < l.size(); i++) {
                    sum += wide(l.get(i), size);
                    gaps += i > 0 && l.get(i).spaceBefore ? 1 : 0;
                }
                double space = !centred && n < lines.size() - 1 && gaps > 0 ? Math.min(gap * 3.4, (width - sum) / gaps) : gap;
                double at = centred ? x + (width - sum - gaps * gap) / 2 : x;
                for (int i = 0; i < l.size(); i++) {
                    Word word = l.get(i);
                    at += i > 0 && word.spaceBefore ? space : 0;
                    double wide = wide(word, size);
                    Rectangle r = text(word.text, font(word, size), word.field == null ? INK : dark, at, baseline + n * leading, LEFT, w);
                    if (word.field != null) {
                        boxes.merge(word.field, r, Rectangle::union);
                    }
                    at += wide;
                }
            }
        }
    }

    // ------------------------------------------------------------------ values

    private static String typeOf(JSONObject vc) {
        JSONArray t = vc.optJSONArray("type");
        for (int i = 0; t != null && i < t.length(); i++) {
            if (!"VerifiableCredential".equals(t.optString(i))) {
                return t.optString(i);
            }
        }
        return "";
    }

    /** The label without its unit, because the unit is printed with the value. */
    private static String label(String field) {
        return CredentialCatalog.label(field).replaceAll(" \\((Rs|percent)\\)$", "");
    }

    /** A signed value as a certificate prints it: 2026-03-14 as 14 March 2026, 480000 as Rs 4,80,000. */
    private String show(String field) {
        String v = claims.optString(field);
        CredentialCatalog.Field f = CredentialCatalog.field(field);
        return switch (f == null ? "" : f.kind()) {
            case "date", "pastDate" -> day(v);
            case "amount" -> v.matches("\\d+(\\.\\d+)?") ? "Rs " + grouped(v) : v;
            case "percent" -> v.isEmpty() ? v : v + "%";
            default -> v;
        };
    }

    static String day(String v) {
        try {
            LocalDate d = LocalDate.parse(v.substring(0, Math.min(10, v.length())));
            return d.getDayOfMonth() + " " + MONTHS[d.getMonthValue() - 1] + " " + d.getYear();
        } catch (DateTimeParseException e) {
            return v;
        }
    }

    /** Indian digit groups: 12345678 is 1,23,45,678. */
    static String grouped(String v) {
        int dot = v.indexOf('.');
        String whole = dot < 0 ? v : v.substring(0, dot);
        if (whole.length() > 3) {
            whole = whole.substring(0, whole.length() - 3).replaceAll("(?<=\\d)(?=(\\d\\d)+$)", ",") + "," + whole.substring(whole.length() - 3);
        }
        return dot < 0 ? whole : whole + v.substring(dot);
    }

    private static final String[] ONES = { "", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten", "Eleven",
            "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen", "Seventeen", "Eighteen", "Nineteen" };
    private static final String[] TENS = { "", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety" };

    /** An amount in words: 480000 is "Rupees Four Lakh Eighty Thousand Only". Empty when it is not an amount. */
    static String inWords(String v) {
        if (!v.matches("\\d{1,12}(\\.\\d{1,2})?")) {
            return "";
        }
        int dot = v.indexOf('.');
        long rupees = Long.parseLong(dot < 0 ? v : v.substring(0, dot));
        int paise = dot < 0 ? 0 : Integer.parseInt((v.substring(dot + 1) + "0").substring(0, 2));
        String t = "Rupees " + (rupees == 0 ? "Zero" : number(rupees));
        return t + (paise == 0 ? "" : " and " + number(paise) + " Paise") + " Only";
    }

    private static String number(long n) {
        long[] units = { 10_000_000L, 100_000L, 1_000L, 100L };
        String[] names = { "Crore", "Lakh", "Thousand", "Hundred" };
        for (int i = 0; i < units.length; i++) {
            if (n >= units[i]) {
                return number(n / units[i]) + " " + names[i] + (n % units[i] == 0 ? "" : " " + number(n % units[i]));
            }
        }
        return n < 20 ? ONES[(int) n] : TENS[(int) n / 10] + (n % 10 == 0 ? "" : " " + ONES[(int) n % 10]);
    }
}
