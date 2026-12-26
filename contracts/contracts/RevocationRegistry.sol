// SPDX-License-Identifier: MIT
pragma solidity ^0.8.20;

import "./DIDRegistry.sol";

/// @title PPSSI-CDA Revocation Registry
/// @notice Smart-contract revocation for lost or wrong certificates, extending the
///         DisIMS "Revoke" algorithm. Every credential is bound to its own holder
///         key pk_c = g^beta_c, which is never shown to verifiers (they only see a
///         fresh pseudonym pk_UA = g^(beta_c * t) per presentation).
///         Revoking = publishing pk_c here. A verifier then tests
///         e(pk_UA, g) == e(pk_c, W) for each published key (DisIMS Revoke).
///         Non-revoked credentials stay unlinkable because their pk_c is never published.
contract RevocationRegistry {
    // [Technology] Smart contract (Solidity): cancels wrong or lost certificates at once
    uint8 public constant ISSUER_REVOKED = 1;   // wrong / invalid certificate, revoked by the issuer
    uint8 public constant HOLDER_LOST = 2;      // lost certificate or leaked key, reported by the holder
    uint8 public constant KEY_COMPROMISED = 3;  // issuer-reported key compromise

    DIDRegistry public immutable didRegistry;

    struct Entry {
        bytes key;      // encoded G1 element pk_c
        bytes proof;    // holder's proof of knowledge of beta_c (empty for issuer revocations)
        uint8 reason;
        address by;
        uint64 at;
    }

    mapping(bytes32 => Entry[]) private entries;     // issuerDidHash => entries
    mapping(bytes32 => bool) private revokedKey;     // keccak(issuerDidHash, keyHash) => bool

    event CredentialRevoked(bytes32 indexed issuerDidHash, bytes32 indexed keyHash, uint8 reason, address by);

    constructor(DIDRegistry registry) {
        didRegistry = registry;
    }

    /// @notice Issuer revokes one of the credentials it issued (wrong certificate, compromise...).
    function revokeByIssuer(string calldata issuerDid, bytes calldata key, uint8 reason) external {
        // [Algorithm P7.2] Revocation: only the controller of the issuer DID can revoke
        require(didRegistry.controllerOf(issuerDid) == msg.sender, "RevocationRegistry: not issuer controller");
        require(reason == ISSUER_REVOKED || reason == KEY_COMPROMISED, "RevocationRegistry: bad reason");
        _add(issuerDid, key, "", reason);
    }

    /// @notice Holder reports a lost certificate. Anyone may submit, because only the issuer and
    ///         the holder know pk_c; the attached Schnorr proof is checked by verifiers off-chain
    ///         (pairing-group arithmetic is not available in the EVM).
    function reportLost(string calldata issuerDid, bytes calldata key, bytes calldata proof) external {
        require(proof.length > 0, "RevocationRegistry: proof required");
        _add(issuerDid, key, proof, HOLDER_LOST);
    }

    function _add(string calldata issuerDid, bytes calldata key, bytes memory proof, uint8 reason) internal {
        require(key.length > 0, "RevocationRegistry: empty key");
        bytes32 i = keccak256(bytes(issuerDid));
        bytes32 kh = keccak256(key);
        bytes32 rk = keccak256(abi.encode(i, kh));
        require(!revokedKey[rk], "RevocationRegistry: already revoked");
        revokedKey[rk] = true;
        entries[i].push(Entry(key, proof, reason, msg.sender, uint64(block.timestamp)));
        emit CredentialRevoked(i, kh, reason, msg.sender);
    }

    function revokedCount(string calldata issuerDid) external view returns (uint256) {
        return entries[keccak256(bytes(issuerDid))].length;
    }

    function revokedAt(string calldata issuerDid, uint256 index)
        external
        view
        returns (bytes memory key, bytes memory proof, uint8 reason, address by, uint64 at)
    {
        Entry storage e = entries[keccak256(bytes(issuerDid))][index];
        return (e.key, e.proof, e.reason, e.by, e.at);
    }

    function isRevoked(string calldata issuerDid, bytes calldata key) external view returns (bool) {
        return revokedKey[keccak256(abi.encode(keccak256(bytes(issuerDid)), keccak256(key)))];
    }
}
