package com.medical.medicalbillportal.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.medical.medicalbillportal.entity.Claim;
import com.medical.medicalbillportal.entity.ClaimReport;

public interface ClaimReportRepository extends JpaRepository<ClaimReport, Long> {

	// Get all reports for a claim — used in FileController
	List<ClaimReport> findByClaimOrderByUploadedAtAsc(Claim claim);

	// Count reports for a claim
	long countByClaim(Claim claim);
}