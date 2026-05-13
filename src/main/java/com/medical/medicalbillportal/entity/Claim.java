package com.medical.medicalbillportal.entity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "claims")
@Getter
@Setter
public class Claim {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(unique = true, nullable = false, updatable = false)
	private String claimId;

	@ManyToOne
	private Employee employee;

	private LocalDate claimDate;

	@Column(name = "bill_no", length = 100)
	private String billNo;

	private Double totalAmount;
	private Double approvedAmount;

	private String status;

	private String billPath;

	private String gstNumber;

	@Column(length = 2000)
	private String remarks;

	private LocalDateTime processedAt;

	// Claim items (medicines/operations)
	@OneToMany(mappedBy = "claim", cascade = CascadeType.ALL, orphanRemoval = true)
	private List<ClaimItem> items;

	// NEW — Reports uploaded by employee
	@OneToMany(mappedBy = "claim", cascade = CascadeType.ALL, orphanRemoval = true)
	private List<ClaimReport> reports;

	@PrePersist
	public void generateClaimId() {
		this.claimId = "CLM-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
		// Only set PENDING if status not already set by service
		if (this.status == null) {
			this.status = "PENDING";
		}
	}
}