package com.fortune4.challanrecovery.imports.entity;

import java.time.Instant;

import com.fortune4.challanrecovery.imports.enums.SyncRunStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "sync_run")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SyncRun {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	
	@Column(nullable = false, length = 30)
	private String source;
	
	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private SyncRunStatus status;
	
	@Column(name = "started_at", nullable = false)
	private Instant startedAt;
	
	@Column(name = "finished_at")
	private Instant finishedAt;
	
	@Column(name = "records_received", nullable = false)
	private int recordsReceived;
	
	@Column(name = "records_inserted", nullable = false)
	private int recordsInserted;
	
	@Column(name = "records_updated", nullable = false)
	private int recordsUpdated;
	
	@Column(name = "records_unchanged", nullable = false)
	private int recordsUnchanged;
	
	@Column(name = "records_rejected", nullable = false)
	private int recordsRejected;
	
	@Column(name = "error_message", length = 1000)
	private String errorMessage;

	@Column(name = "last_cursor", length = 500)
	private String lastCursor;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;
	
	public static SyncRun start(String source) {
        SyncRun r = new SyncRun();
        r.source = source;
        r.status = SyncRunStatus.RUNNING;
        Instant now = Instant.now();
        r.startedAt = now;
        r.updatedAt = now;
        return r;
    }

    public void finish(SyncRunStatus status, ImportCounts c, String error) {
        this.status = status;
        Instant now = Instant.now();
        this.finishedAt = now;
        this.updatedAt = now;
        this.recordsReceived = c.received;
        this.recordsInserted = c.inserted;
        this.recordsUpdated = c.updated;
        this.recordsUnchanged = c.unchanged;
        this.recordsRejected = c.rejected;
        this.errorMessage = error == null ? null : error.substring(0, Math.min(error.length(), 1000));
    }

}
