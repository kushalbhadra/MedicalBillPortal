package com.medical.medicalbillportal.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "claim_reports")
@Getter
@Setter
public class ClaimReport {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	// Which claim this report belongs to
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "claim_id", nullable = false)
	private Claim claim;

	// File name stored on disk — e.g. UUID_report.pdf
	@Column(name = "file_name", nullable = false)
	private String fileName;

	// Original file name shown to user
	@Column(name = "original_name")
	private String originalName;

	// MIME type — application/pdf or image/jpeg etc
	@Column(name = "file_type")
	private String fileType;

	// Upload timestamp
	private LocalDateTime uploadedAt;

	@PrePersist
	public void setUploadTime() {
		this.uploadedAt = LocalDateTime.now();
	}
}