package com.civicos.platform.domain.report.evidence;

/** Where photos are kept. Keys are chosen by the storage, never by a user. */
public interface EvidenceStorage {

    String save(byte[] content);

    byte[] load(String key);

    void delete(String key);
}
