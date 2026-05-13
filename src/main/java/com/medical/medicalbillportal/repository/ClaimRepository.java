package com.medical.medicalbillportal.repository;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.medical.medicalbillportal.entity.Claim;
import com.medical.medicalbillportal.entity.Employee;

@Repository
public interface ClaimRepository extends JpaRepository<Claim, Long> {

	// Employee's claims — most recent first
	List<Claim> findByEmployeeOrderByIdDesc(Employee employee);

	// By employee ID — most recent first
	List<Claim> findByEmployeeIdOrderByIdDesc(Long employeeId);

	// By status — most recent first
	List<Claim> findByStatusOrderByIdDesc(String status);

	// Keep old ones for compatibility
	List<Claim> findByEmployee(Employee employee);

	List<Claim> findByEmployeeId(Long employeeId);

	List<Claim> findByStatus(String status);

	// Duplicate check
	boolean existsByGstNumberAndClaimDateAndTotalAmount(String gstNumber, LocalDate claimDate, double totalAmount);

	// ---- Stats queries for Reception/Medical modals ----

	// Count all claims by status
	long countByStatus(String status);

	// Claims by status with employee info — for modal list
	@Query("SELECT c FROM Claim c JOIN FETCH c.employee WHERE c.status = :status ORDER BY c.id DESC")
	List<Claim> findByStatusWithEmployee(@Param("status") String status);

	// All claims handled by reception (all statuses except SUBMITTED/PENDING)
	@Query("SELECT c FROM Claim c JOIN FETCH c.employee WHERE c.status NOT IN ('PENDING', 'SUBMITTED') ORDER BY c.id DESC")
	List<Claim> findAllProcessedByReception();
}