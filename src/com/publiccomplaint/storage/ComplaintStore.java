package com.publiccomplaint.storage;

import com.publiccomplaint.model.Complaint;
import java.util.List;

/**
 * Storage abstraction for the complaint collection
 * (docs/03_SDD.md section 25.1: "The GUI never touches the storage directly").
 *
 * <p>Two implementations exist:</p>
 * <ul>
 *   <li>{@link FileManager} — the classic JSON file store
 *       ({@code data/complaints.json}, SDD section 26), used by the classic
 *       application and the smoke tests.</li>
 *   <li>the backend MySQL store (backend JPA repository) — used by the REST
 *       service so the database is the source of persistent complaint data.</li>
 * </ul>
 *
 * <p>The contract is intentionally identical to the FileManager operations
 * (save, load, upsert). Storage failures are always reported as
 * {@link StorageException} with a user-readable message — never swallowed.</p>
 */
public interface ComplaintStore {

    /**
     * Replaces the stored collection with the given complaints.
     *
     * @throws StorageException on any storage failure
     */
    void saveAll(List<Complaint> complaints) throws StorageException;

    /**
     * Loads all complaints. A missing store (first launch) yields an empty
     * list; corrupted records raise {@link StorageException} instead of being
     * silently dropped.
     *
     * @throws StorageException on any storage or data-corruption failure
     */
    List<Complaint> loadAll() throws StorageException;

    /**
     * Inserts a complaint or replaces the stored one with the same id.
     *
     * @return true if an existing complaint was replaced
     * @throws StorageException on any storage failure
     */
    boolean upsert(Complaint complaint) throws StorageException;
}
