const { expect } = require("chai");
const { ethers } = require("hardhat");

describe("PPSSI-CDA smart contracts", function () {
  let gov, eduAuth, finAuth, jntua, bank, holder, stranger;
  let did, trust, rev;

  beforeEach(async () => {
    [gov, eduAuth, finAuth, jntua, bank, holder, stranger] = await ethers.getSigners();
    did = await (await ethers.getContractFactory("DIDRegistry")).deploy();
    trust = await (await ethers.getContractFactory("TrustRegistry")).deploy();
    rev = await (await ethers.getContractFactory("RevocationRegistry")).deploy(await did.getAddress());
    await trust.registerDomain("education", eduAuth.address);
    await trust.registerDomain("finance", finAuth.address);
  });

  describe("DIDRegistry", () => {
    it("registers and resolves a did:ppssi document", async () => {
      await did.connect(jntua).register("did:ppssi:education:jntua", '{"id":"did:ppssi:education:jntua"}');
      const [doc, controller, active] = await did.resolve("did:ppssi:education:jntua");
      expect(doc).to.equal('{"id":"did:ppssi:education:jntua"}');
      expect(controller).to.equal(jntua.address);
      expect(active).to.equal(true);
    });
    it("rejects duplicates, other DID methods and updates by non-controllers", async () => {
      await did.connect(jntua).register("did:ppssi:education:jntua", "{}");
      await expect(did.connect(stranger).register("did:ppssi:education:jntua", "{}")).to.be.revertedWith(
        "DIDRegistry: DID already registered"
      );
      await expect(did.register("did:web:example.com", "{}")).to.be.revertedWith("DIDRegistry: unsupported DID method");
      await expect(did.connect(stranger).update("did:ppssi:education:jntua", "{x}")).to.be.revertedWith(
        "DIDRegistry: not controller"
      );
    });
    it("deactivates a DID", async () => {
      await did.connect(jntua).register("did:ppssi:education:jntua", "{}");
      await did.connect(jntua).deactivate("did:ppssi:education:jntua");
      const [, , active] = await did.resolve("did:ppssi:education:jntua");
      expect(active).to.equal(false);
    });
  });

  describe("TrustRegistry", () => {
    it("only governance registers domains", async () => {
      await expect(trust.connect(stranger).registerDomain("health", stranger.address)).to.be.revertedWith(
        "TrustRegistry: not governance"
      );
    });
    it("domain authority accredits its own issuers only", async () => {
      await trust.connect(eduAuth).accreditIssuer("education", "did:ppssi:education:jntua", "DegreeCredential", true);
      expect(await trust.isAccredited("did:ppssi:education:jntua", "DegreeCredential")).to.equal(true);
      expect(await trust.isAccredited("did:ppssi:education:jntua", "LoanCredential")).to.equal(false);
      await expect(
        trust.connect(finAuth).accreditIssuer("education", "did:ppssi:education:fake", "DegreeCredential", true)
      ).to.be.revertedWith("TrustRegistry: not domain authority");
      await expect(
        trust.connect(eduAuth).accreditIssuer("education", "did:ppssi:finance:sbi", "DegreeCredential", true)
      ).to.be.revertedWith("TrustRegistry: issuer DID not in this domain");
    });
    it("cross-domain trust is decided by the verifying domain", async () => {
      expect(await trust.isTrusted("finance", "education", "DegreeCredential")).to.equal(false);
      await expect(
        trust.connect(eduAuth).setCrossDomainTrust("finance", "education", "DegreeCredential", true)
      ).to.be.revertedWith("TrustRegistry: not domain authority");
      await trust.connect(finAuth).setCrossDomainTrust("finance", "education", "DegreeCredential", true);
      expect(await trust.isTrusted("finance", "education", "DegreeCredential")).to.equal(true);
      expect(await trust.isTrusted("education", "finance", "DegreeCredential")).to.equal(false);
      expect(await trust.isTrusted("education", "education", "anything")).to.equal(true);
    });
    it("suspending a domain removes trust and accreditation", async () => {
      await trust.connect(eduAuth).accreditIssuer("education", "did:ppssi:education:jntua", "DegreeCredential", true);
      await trust.connect(finAuth).setCrossDomainTrust("finance", "education", "DegreeCredential", true);
      await trust.setDomainActive("education", false);
      expect(await trust.isAccredited("did:ppssi:education:jntua", "DegreeCredential")).to.equal(false);
      expect(await trust.isTrusted("finance", "education", "DegreeCredential")).to.equal(false);
    });
  });

  describe("RevocationRegistry", () => {
    const key = "0x" + "ab".repeat(128);
    beforeEach(async () => {
      await did.connect(jntua).register("did:ppssi:education:jntua", "{}");
    });
    it("issuer revokes a wrong certificate immediately", async () => {
      await expect(rev.connect(jntua).revokeByIssuer("did:ppssi:education:jntua", key, 1)).to.emit(
        rev,
        "CredentialRevoked"
      );
      expect(await rev.isRevoked("did:ppssi:education:jntua", key)).to.equal(true);
      expect(await rev.revokedCount("did:ppssi:education:jntua")).to.equal(1n);
      const [k, proof, reason, by] = await rev.revokedAt("did:ppssi:education:jntua", 0);
      expect(k).to.equal(key);
      expect(proof).to.equal("0x");
      expect(reason).to.equal(1n);
      expect(by).to.equal(jntua.address);
    });
    it("only the issuer's DID controller can issuer-revoke", async () => {
      await expect(rev.connect(stranger).revokeByIssuer("did:ppssi:education:jntua", key, 1)).to.be.revertedWith(
        "RevocationRegistry: not issuer controller"
      );
    });
    it("holder reports a lost certificate with a proof, no double revocation", async () => {
      await rev.connect(holder).reportLost("did:ppssi:education:jntua", key, "0x1234");
      const [, proof, reason] = await rev.revokedAt("did:ppssi:education:jntua", 0);
      expect(proof).to.equal("0x1234");
      expect(reason).to.equal(2n);
      await expect(rev.connect(jntua).revokeByIssuer("did:ppssi:education:jntua", key, 1)).to.be.revertedWith(
        "RevocationRegistry: already revoked"
      );
      await expect(rev.connect(holder).reportLost("did:ppssi:education:jntua", key, "0x")).to.be.revertedWith(
        "RevocationRegistry: proof required"
      );
    });
  });
});
