package com.publiccomplaint.storage;

import com.publiccomplaint.model.Complaint;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

/**
 * MySQL-backed implementation of the classic {@link ComplaintStore}
 * abstraction. The {@code ComplaintManager} workflow (validation → AI →
 * department → similarity → priority → applyAnalysis → persist) runs against
 * this store unchanged; the database is the source of persistent complaint
 * data.
 *
 * <p>Every failure — connectivity, SQL, constraint violation — surfaces as the
 * classic checked {@link StorageException} with a user-readable message, which
 * the REST layer maps to HTTP 503/500 with the shared error shape.</p>
 */
@Repository
public class MysqlComplaintStore implements ComplaintStore {

    private final ComplaintRepository repository;

    public MysqlComplaintStore(ComplaintRepository repository) {
        if (repository == null) {
            throw new IllegalArgumentException("repository must not be null");
        }
        this.repository = repository;
    }

    @Override
    public void saveAll(List<Complaint> complaints) throws StorageException {
        if (complaints == null) {
            throw new IllegalArgumentException("complaints must not be null");
        }
        try {
            Map<String, Complaint> byId = new LinkedHashMap<>();
            for (Complaint complaint : complaints) {
                byId.put(complaint.getId(), complaint);
            }
            repository.deleteAllInBatch();
            for (Complaint complaint : byId.values()) {
                repository.saveAndFlush(ComplaintEntityMapper.toEntity(complaint));
            }
        } catch (RuntimeException e) {
            throw new StorageException("Unable to save complaints to the database.", e);
        }
    }

    @Override
    public List<Complaint> loadAll() throws StorageException {
        try {
            List<Complaint> complaints = new ArrayList<>();
            for (ComplaintEntity entity : repository.findAll()) {
                complaints.add(repository.toDomain(entity));
            }
            return complaints;
        } catch (RuntimeException e) {
            throw new StorageException("Unable to load complaints from the database.", e);
        }
    }

    @Override
    public boolean upsert(Complaint complaint) throws StorageException {
        if (complaint == null) {
            throw new IllegalArgumentException("complaint must not be null");
        }
        try {
            boolean replaced = repository.existsById(complaint.getId());
            repository.save(ComplaintEntityMapper.toEntity(complaint));
            return replaced;
        } catch (RuntimeException e) {
            throw new StorageException("Unable to save complaint " + complaint.getId()
                    + " to the database.", e);
        }
    }
}
