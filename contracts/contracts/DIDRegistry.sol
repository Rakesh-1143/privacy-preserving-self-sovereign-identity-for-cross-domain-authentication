// SPDX-License-Identifier: MIT
pragma solidity ^0.8.20;

/// @title PPSSI-CDA DID Registry
/// @notice Anchors W3C DID documents for the did:ppssi method on-chain, so that
///         any organisation in any domain resolves the same issuer keys and the
///         same domain public parameters (the "common digital ID format").
///         DID syntax: did:ppssi:<domain>            (a domain authority)
///                     did:ppssi:<domain>:<entity>   (an issuer / verifier)
contract DIDRegistry {
    struct Record {
        address controller;
        string document;   // W3C DID Core JSON document
        bytes32 docHash;   // keccak256 of the document, for cheap integrity checks
        uint64 updated;
        bool active;
    }

    // [Technology] Smart contract (Solidity): W3C DID documents on Ethereum, readable by every domain
    mapping(bytes32 => Record) private records;

    event DIDRegistered(bytes32 indexed didHash, string did, address indexed controller);
    event DIDUpdated(bytes32 indexed didHash, string did, bytes32 docHash);
    event DIDDeactivated(bytes32 indexed didHash, string did);

    // [Technique] Access control: only the account that registered a DID can change it
    modifier onlyController(string calldata did) {
        require(records[keccak256(bytes(did))].controller == msg.sender, "DIDRegistry: not controller");
        _;
    }

    function register(string calldata did, string calldata document) external {
        bytes32 k = keccak256(bytes(did));
        require(records[k].controller == address(0), "DIDRegistry: DID already registered");
        require(_startsWith(bytes(did), bytes("did:ppssi:")), "DIDRegistry: unsupported DID method");
        records[k] = Record(msg.sender, document, keccak256(bytes(document)), uint64(block.timestamp), true);
        emit DIDRegistered(k, did, msg.sender);
    }

    function update(string calldata did, string calldata document) external onlyController(did) {
        bytes32 k = keccak256(bytes(did));
        require(records[k].active, "DIDRegistry: DID deactivated");
        records[k].document = document;
        records[k].docHash = keccak256(bytes(document));
        records[k].updated = uint64(block.timestamp);
        emit DIDUpdated(k, did, records[k].docHash);
    }

    function deactivate(string calldata did) external onlyController(did) {
        bytes32 k = keccak256(bytes(did));
        records[k].active = false;
        records[k].updated = uint64(block.timestamp);
        emit DIDDeactivated(k, did);
    }

    function resolve(string calldata did)
        external
        view
        returns (string memory document, address controller, bool active, uint64 updated)
    {
        Record storage r = records[keccak256(bytes(did))];
        return (r.document, r.controller, r.active, r.updated);
    }

    function controllerOf(string calldata did) external view returns (address) {
        return records[keccak256(bytes(did))].controller;
    }

    function _startsWith(bytes memory s, bytes memory prefix) internal pure returns (bool) {
        if (s.length < prefix.length) return false;
        for (uint256 i = 0; i < prefix.length; i++) {
            if (s[i] != prefix[i]) return false;
        }
        return true;
    }
}
