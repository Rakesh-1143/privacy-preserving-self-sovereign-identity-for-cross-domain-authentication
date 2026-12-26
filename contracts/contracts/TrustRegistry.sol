// SPDX-License-Identifier: MIT
pragma solidity ^0.8.20;

/// @title PPSSI-CDA Cross-Domain Trust Registry
/// @notice Records which organisations are accredited issuers inside each domain
///         (education, healthcare, finance, government, ...) and which credential
///         types one domain agrees to accept from another domain. This is the
///         "method to verify certificates between organisations".
contract TrustRegistry {
    // [Technology] Smart contract (Solidity): accreditation and cross-domain trust rules
    address public governance; // the consortium that admits domains

    struct Domain {
        address authority; // the domain authority account (e.g. a university board)
        bool active;
        bool exists;
    }

    mapping(bytes32 => Domain) private domains;                         // domainHash => Domain
    mapping(bytes32 => bytes32) private issuerDomainOf;                  // issuerDidHash => domainHash
    mapping(bytes32 => mapping(bytes32 => bool)) private accredited;     // issuerDidHash => typeHash => bool
    mapping(bytes32 => bool) private crossTrust;                         // keccak(verifierDom, issuerDom, type) => bool

    event DomainRegistered(string domainId, address authority);
    event DomainStatusChanged(string domainId, bool active);
    event IssuerAccredited(string domainId, string issuerDid, string credentialType, bool accredited);
    event CrossDomainTrustSet(string verifierDomain, string issuerDomain, string credentialType, bool trusted);

    modifier onlyGovernance() {
        require(msg.sender == governance, "TrustRegistry: not governance");
        _;
    }

    // [Technique] Access control: only the authority of a domain can write that domain's rules
    modifier onlyAuthority(string calldata domainId) {
        Domain storage d = domains[keccak256(bytes(domainId))];
        require(d.exists && d.authority == msg.sender, "TrustRegistry: not domain authority");
        _;
    }

    constructor() {
        governance = msg.sender;
    }

    function registerDomain(string calldata domainId, address authority) external onlyGovernance {
        bytes32 k = keccak256(bytes(domainId));
        require(!domains[k].exists, "TrustRegistry: domain exists");
        domains[k] = Domain(authority, true, true);
        emit DomainRegistered(domainId, authority);
    }

    function setDomainActive(string calldata domainId, bool active) external onlyGovernance {
        bytes32 k = keccak256(bytes(domainId));
        require(domains[k].exists, "TrustRegistry: unknown domain");
        domains[k].active = active;
        emit DomainStatusChanged(domainId, active);
    }

    /// @notice A domain authority accredits an issuer DID of its own domain for one credential type.
    function accreditIssuer(string calldata domainId, string calldata issuerDid, string calldata credentialType, bool ok)
        external
        onlyAuthority(domainId)
    {
        require(
            _startsWith(bytes(issuerDid), abi.encodePacked("did:ppssi:", domainId, ":")),
            "TrustRegistry: issuer DID not in this domain"
        );
        bytes32 i = keccak256(bytes(issuerDid));
        issuerDomainOf[i] = keccak256(bytes(domainId));
        accredited[i][keccak256(bytes(credentialType))] = ok;
        emit IssuerAccredited(domainId, issuerDid, credentialType, ok);
    }

    /// @notice The verifying domain decides which credential types it accepts from another domain.
    function setCrossDomainTrust(
        string calldata verifierDomain,
        string calldata issuerDomain,
        string calldata credentialType,
        bool trusted
    ) external onlyAuthority(verifierDomain) {
        require(domains[keccak256(bytes(issuerDomain))].exists, "TrustRegistry: unknown issuer domain");
        crossTrust[_trustKey(verifierDomain, issuerDomain, credentialType)] = trusted;
        emit CrossDomainTrustSet(verifierDomain, issuerDomain, credentialType, trusted);
    }

    // ----- views -----

    function domainAuthority(string calldata domainId) external view returns (address authority, bool active) {
        Domain storage d = domains[keccak256(bytes(domainId))];
        return (d.authority, d.exists && d.active);
    }

    function isAccredited(string calldata issuerDid, string calldata credentialType) public view returns (bool) {
        bytes32 i = keccak256(bytes(issuerDid));
        bytes32 dom = issuerDomainOf[i];
        if (dom == bytes32(0) || !domains[dom].active) return false;
        return accredited[i][keccak256(bytes(credentialType))];
    }

    function isTrusted(string calldata verifierDomain, string calldata issuerDomain, string calldata credentialType)
        public
        view
        returns (bool)
    {
        // [Algorithm P3.2] Cross-Domain Trust Rule: both domains active, and the same domain or a trust rule exists
        Domain storage v = domains[keccak256(bytes(verifierDomain))];
        Domain storage s = domains[keccak256(bytes(issuerDomain))];
        if (!(v.exists && v.active && s.exists && s.active)) return false;
        if (keccak256(bytes(verifierDomain)) == keccak256(bytes(issuerDomain))) return true; // same domain
        return crossTrust[_trustKey(verifierDomain, issuerDomain, credentialType)];
    }

    function _trustKey(string calldata a, string calldata b, string calldata t) internal pure returns (bytes32) {
        return keccak256(abi.encode(a, b, t));
    }

    function _startsWith(bytes memory s, bytes memory prefix) internal pure returns (bool) {
        if (s.length < prefix.length) return false;
        for (uint256 i = 0; i < prefix.length; i++) {
            if (s[i] != prefix[i]) return false;
        }
        return true;
    }
}
