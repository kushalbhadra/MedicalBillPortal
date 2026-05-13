package com.medical.medicalbillportal.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.medical.medicalbillportal.entity.Claim;
import com.medical.medicalbillportal.entity.ClaimHistory;
import com.medical.medicalbillportal.entity.ClaimItem;
import com.medical.medicalbillportal.entity.ClaimReport;
import com.medical.medicalbillportal.entity.ClaimStatus;
import com.medical.medicalbillportal.entity.FinancePayment;
import com.medical.medicalbillportal.entity.ItemStatus;
import com.medical.medicalbillportal.repository.ClaimHistoryRepository;
import com.medical.medicalbillportal.repository.ClaimReportRepository;
import com.medical.medicalbillportal.repository.ClaimRepository;

@Service
@Transactional // ALL methods atomic — if anything fails, everything rolls back
public class ClaimService {

	private static final Logger log = LoggerFactory.getLogger(ClaimService.class);

	@Autowired
	private ClaimRepository claimRepository;
	@Autowired
	private ClaimHistoryRepository historyRepository;
	@Autowired
	private ClaimReportRepository reportRepository;
	@Autowired
	private FinancePaymentService financePaymentService;

	private final String uploadDir = "uploads/bills/";
	private final String reportUploadDir = "uploads/reports/";

	// ============================================================
	// 1. SUBMIT CLAIM
	// ============================================================
	public Claim submitClaim(Claim claim, MultipartFile file, MultipartFile[] reports) throws IOException {

		// Set date if not already set by controller
		if (claim.getClaimDate() == null) {
			claim.setClaimDate(LocalDate.now());
		}

		// Duplicate check
		boolean exists = claimRepository.existsByGstNumberAndClaimDateAndTotalAmount(claim.getGstNumber(),
				claim.getClaimDate(), claim.getTotalAmount());
		if (exists) {
			throw new RuntimeException("Duplicate claim detected for same GST, date and amount!");
		}

		// Validate bill file
		validateFile(file, "Bill");

		// Save bill file to disk
		String fileName = saveFileToDisk(file, uploadDir);
		claim.setBillPath(fileName);
		claim.setStatus("SUBMITTED");
		claim.setApprovedAmount(0.0);

		// Link items to claim and calculate amount
		if (claim.getItems() != null) {
			for (ClaimItem item : claim.getItems()) {
				if (item != null && item.getItemName() != null && !item.getItemName().isBlank()) {
					item.setClaim(claim);
					// Calculate line amount = qty x price
					item.setAmount((double) item.getQuantity() * item.getPrice());
				}
			}
			// Remove empty rows that JS might have sent
			claim.getItems().removeIf(i -> i == null || i.getItemName() == null || i.getItemName().isBlank());
		}

		// Save claim first to get generated ID
		Claim saved = claimRepository.save(claim);

		// Save reports — MANDATORY
		if (reports == null || reports.length == 0) {
			throw new RuntimeException("Medical reports are mandatory!");
		}

		boolean hasValidReport = false;
		for (MultipartFile report : reports) {
			if (report == null || report.isEmpty())
				continue;

			validateFile(report, "Report");
			hasValidReport = true;

			String reportFileName = saveFileToDisk(report, reportUploadDir);

			// Save to claim_reports table
			ClaimReport claimReport = new ClaimReport();
			claimReport.setClaim(saved);
			claimReport.setFileName(reportFileName);
			claimReport.setOriginalName(report.getOriginalFilename());
			claimReport.setFileType(report.getContentType());
			reportRepository.save(claimReport);
		}

		if (!hasValidReport) {
			throw new RuntimeException("At least one valid medical report is required!");
		}

		// Save submission history
		saveHistory(saved, "PENDING", "SUBMITTED", "EMPLOYEE", "Claim submitted by employee");

		return saved;
	}

	// ============================================================
	// 2. RECEPTION VERIFICATION
	// ============================================================
	public Claim verifyClaim(Long claimId, boolean received, String remarks) {
		Claim claim = findClaim(claimId);
		String oldStatus = claim.getStatus();

		if (received) {
			claim.setStatus("RECEPTION_VERIFIED");
			appendRemarks(claim, "Reception: Hard copy received");
			saveHistory(claim, oldStatus, "RECEPTION_VERIFIED", "RECEPTION", "Hard copy received");
		} else {
			claim.setStatus("RECEPTION_REJECTED");
			String message = (remarks != null && !remarks.isBlank()) ? remarks : "Hard copy not submitted";
			appendRemarks(claim, "Rejected by Reception: " + message);
			// FIX: was saving "REJECTED" — now correctly saves "RECEPTION_REJECTED"
			saveHistory(claim, oldStatus, "RECEPTION_REJECTED", "RECEPTION", message);
		}

		return claimRepository.save(claim);
	}

	// ============================================================
	// 3. MEDICAL — Simple approve (amount typed manually)
	// ============================================================
	public Claim approveClaim(Long claimId, Double approvedAmount, String remarks) {
		Claim claim = findClaim(claimId);
		String oldStatus = claim.getStatus();

		// FIX: Validate approved amount cannot exceed total
		if (approvedAmount == null || approvedAmount <= 0) {
			throw new RuntimeException("Approved amount must be greater than 0.");
		}
		if (claim.getTotalAmount() != null && approvedAmount > claim.getTotalAmount()) {
			throw new RuntimeException("Approved amount ₹" + approvedAmount + " cannot exceed total claim amount ₹"
					+ claim.getTotalAmount());
		}

		claim.setApprovedAmount(approvedAmount);
		appendRemarks(claim, remarks);
		claim.setStatus("MEDICAL_APPROVED");
		saveHistory(claim, oldStatus, "MEDICAL_APPROVED", "MEDICAL", remarks);

		return claimRepository.save(claim);
	}

	// ============================================================
	// 4. MEDICAL — Item-level review (new feature)
	// Medical officer checks each item, system calculates approved amount
	// ============================================================
	public Claim processMedicalItems(Long claimId, List<ClaimItem> items, String overallRemarks) {
		Claim claim = findClaim(claimId);
		String oldStatus = claim.getStatus();

		if (items == null || items.isEmpty()) {
			throw new RuntimeException("No items provided for review.");
		}

		double totalApproved = 0;
		boolean allRejected = true;

		for (ClaimItem item : items) {
			item.setClaim(claim);

			if (item.isCovered()) {
				// Covered — approve full amount
				double approvedAmt = (double) item.getQuantity() * item.getPrice();
				item.setAmount(approvedAmt);
				item.setApprovedQuantity(item.getQuantity());
				item.setStatus(ItemStatus.APPROVED);
				totalApproved += approvedAmt;
				allRejected = false;
			} else {
				// Not covered — reject this item
				item.setAmount(0.0);
				item.setApprovedQuantity(0);
				item.setStatus(ItemStatus.REJECTED);
			}
		}

		claim.setItems(items);
		claim.setApprovedAmount(totalApproved);

		// If all items rejected — claim rejected, else approved
		String newStatus = allRejected ? "MEDICAL_REJECTED" : "MEDICAL_APPROVED";
		claim.setStatus(newStatus);

		String historyRemarks = overallRemarks != null && !overallRemarks.isBlank() ? overallRemarks
				: (allRejected ? "All items rejected by Medical Officer"
						: "Partial/Full approval by Medical Officer. Approved: ₹" + totalApproved);

		appendRemarks(claim, historyRemarks);
		saveHistory(claim, oldStatus, newStatus, "MEDICAL", historyRemarks);

		return claimRepository.save(claim);
	}

	// ============================================================
	// 5. MEDICAL REJECTION
	// ============================================================
	public Claim rejectClaim(Long claimId, String remarks) {
		Claim claim = findClaim(claimId);
		String oldStatus = claim.getStatus();
		appendRemarks(claim, remarks);
		claim.setStatus("MEDICAL_REJECTED");
		saveHistory(claim, oldStatus, "MEDICAL_REJECTED", "MEDICAL", remarks);
		return claimRepository.save(claim);
	}

	// ============================================================
	// 6. FINANCE — Approve payment
	// ============================================================
	public Claim approvePayment(Long claimId) {
		Claim claim = findClaim(claimId);
		String oldStatus = claim.getStatus();

		ClaimStatus current = ClaimStatus.fromCode(claim.getStatus());
		if (current == ClaimStatus.FINANCE_PAID) {
			throw new RuntimeException("Payment already processed for this claim.");
		}
		if (current != ClaimStatus.MEDICAL_APPROVED) {
			throw new RuntimeException("Cannot approve payment. Current status: " + claim.getStatus());
		}
		if (claim.getApprovedAmount() == null || claim.getApprovedAmount() <= 0) {
			throw new RuntimeException("Approved amount must be greater than 0 before payment.");
		}

		claim.setStatus(ClaimStatus.FINANCE_PAID.getCode());
		claim.setProcessedAt(LocalDateTime.now());
		appendRemarks(claim, "Finance approved payment.");
		saveHistory(claim, oldStatus, "FINANCE_PAID", "FINANCE", "Payment completed");

		Claim savedClaim = claimRepository.save(claim);

		// Save payment record
		FinancePayment payment = FinancePayment.builder().claim(savedClaim)
				.paymentAmount(savedClaim.getApprovedAmount()).paymentDate(LocalDate.now()).build();
		financePaymentService.processPayment(payment);

		return savedClaim;
	}

	// Alias for backward compatibility
	public Claim markAsPaid(Long claimId) {
		return approvePayment(claimId);
	}

	// ============================================================
	// 7. FINANCE — Reject payment
	// ============================================================
	public Claim rejectPayment(Long claimId, String remarks) {
		Claim claim = findClaim(claimId);
		String oldStatus = claim.getStatus();

		ClaimStatus current = ClaimStatus.fromCode(claim.getStatus());
		if (current == ClaimStatus.FINANCE_PAID) {
			throw new RuntimeException("Payment already processed.");
		}
		if (current != ClaimStatus.MEDICAL_APPROVED) {
			throw new RuntimeException("Cannot reject. Current status: " + claim.getStatus());
		}

		claim.setStatus(ClaimStatus.FINANCE_REJECTED.getCode());
		claim.setProcessedAt(LocalDateTime.now());
		appendRemarks(claim, remarks != null ? remarks : "Finance rejected payment.");
		saveHistory(claim, oldStatus, "FINANCE_REJECTED", "FINANCE", remarks);

		return claimRepository.save(claim);
	}

	// ============================================================
	// 8. FINANCE — Hold payment
	// ============================================================
	public Claim holdPayment(Long claimId, String remarks) {
		Claim claim = findClaim(claimId);
		String oldStatus = claim.getStatus();

		ClaimStatus current = ClaimStatus.fromCode(claim.getStatus());
		if (current == ClaimStatus.FINANCE_PAID) {
			throw new RuntimeException("Payment already processed.");
		}
		if (current != ClaimStatus.MEDICAL_APPROVED) {
			throw new RuntimeException("Cannot hold. Current status: " + claim.getStatus());
		}

		claim.setStatus(ClaimStatus.FINANCE_HOLD.getCode());
		claim.setProcessedAt(LocalDateTime.now());
		appendRemarks(claim, remarks != null ? remarks : "Payment held.");
		saveHistory(claim, oldStatus, "FINANCE_HOLD", "FINANCE", remarks);

		return claimRepository.save(claim);
	}

	// ============================================================
	// 9. ROLLBACK
	// ============================================================
	public Claim rollbackClaim(Long claimId, String role, String remarks) {
		Claim claim = findClaim(claimId);
		String oldStatus = claim.getStatus();

		if ("MEDICAL".equalsIgnoreCase(role)) {
			if ("RECEPTION_VERIFIED".equals(oldStatus) || "MEDICAL_REJECTED".equals(oldStatus)) {
				claim.setStatus("SUBMITTED");
				String msg = (remarks != null && !remarks.isBlank()) ? "Returned by Medical: " + remarks.trim()
						: "Returned by Medical Officer";
				appendRemarks(claim, msg);
				saveHistory(claim, oldStatus, "SUBMITTED", "MEDICAL", msg);
			} else {
				throw new RuntimeException("Rollback not allowed from status: " + oldStatus);
			}
		} else if ("FINANCE".equalsIgnoreCase(role)) {
			if ("FINANCE_REJECTED".equals(oldStatus) || "FINANCE_HOLD".equals(oldStatus)) {
				claim.setStatus("MEDICAL_APPROVED");
				String msg = (remarks != null && !remarks.isBlank()) ? "Returned by Finance: " + remarks.trim()
						: "Returned by Finance Officer";
				appendRemarks(claim, msg);
				saveHistory(claim, oldStatus, "MEDICAL_APPROVED", "FINANCE", msg);
			} else {
				throw new RuntimeException("Rollback not allowed from status: " + oldStatus);
			}
		} else {
			throw new RuntimeException("Invalid role for rollback: " + role);
		}

		return claimRepository.save(claim);
	}

	public Claim rollbackClaim(Long claimId, String role) {
		return rollbackClaim(claimId, role, null);
	}

	// ============================================================
	// STATISTICS — for modal popups
	// ============================================================

	// Reception lifetime stats
	public long countByStatus(String status) {
		return claimRepository.countByStatus(status);
	}

	public List<Claim> getClaimsForModal(String status) {
		return claimRepository.findByStatusWithEmployee(status);
	}

	// ============================================================
	// HELPERS
	// ============================================================
	public List<Claim> getAllClaims() {
		return claimRepository.findAll();
	}

	public Claim getClaimById(Long id) {
		return claimRepository.findById(id).orElse(null);
	}

	public void deleteClaim(Long id) {
		claimRepository.deleteById(id);
	}

	public List<Claim> getClaimsByEmployee(Long employeeId) {
		// FIXED: now returns most recent first
		return claimRepository.findByEmployeeIdOrderByIdDesc(employeeId);
	}

	public List<Claim> getClaimsByStatus(String status) {
		// FIXED: now returns most recent first
		return claimRepository.findByStatusOrderByIdDesc(status);
	}

	public long getTotalClaims() {
		return claimRepository.count();
	}

	public long getApprovedClaims() {
		return claimRepository.findByStatus(ClaimStatus.FINANCE_PAID.getCode()).size();
	}

	public long getPendingClaims() {
		return claimRepository.findByStatus(ClaimStatus.SUBMITTED.getCode()).size()
				+ claimRepository.findByStatus(ClaimStatus.RECEPTION_VERIFIED.getCode()).size();
	}

	public long getRejectedClaims() {
		return claimRepository.findByStatus(ClaimStatus.FINANCE_REJECTED.getCode()).size()
				+ claimRepository.findByStatus(ClaimStatus.MEDICAL_REJECTED.getCode()).size();
	}

	// ============================================================
	// PRIVATE HELPERS
	// ============================================================
	private Claim findClaim(Long id) {
		return claimRepository.findById(id).orElseThrow(() -> new RuntimeException("Claim not found: " + id));
	}

	private void validateFile(MultipartFile file, String label) {
		if (file == null || file.isEmpty()) {
			throw new RuntimeException(label + " file is required!");
		}
		String type = file.getContentType();
		if (type == null || (!type.equals("application/pdf") && !type.equals("image/jpeg") && !type.equals("image/png")
				&& !type.equals("image/jpg"))) {
			throw new RuntimeException(label + ": only PDF, JPG, PNG allowed!");
		}
		if (file.getSize() > 1024 * 1024) {
			throw new RuntimeException(label + " too large! Max 1MB allowed.");
		}
	}

	private String saveFileToDisk(MultipartFile file, String dir) throws IOException {
		String fileName = UUID.randomUUID() + "_" + file.getOriginalFilename();
		Path path = Paths.get(dir + fileName);
		Files.createDirectories(path.getParent());
		Files.copy(file.getInputStream(), path, StandardCopyOption.REPLACE_EXISTING);
		return fileName;
	}

	private void appendRemarks(Claim claim, String newRemarks) {
		if (newRemarks == null || newRemarks.isBlank())
			return;
		String existing = claim.getRemarks();
		claim.setRemarks((existing == null || existing.isBlank()) ? newRemarks.trim()
				: existing.trim() + "\n" + newRemarks.trim());
	}

	private void saveHistory(Claim claim, String oldStatus, String newStatus, String role, String remarks) {
		ClaimHistory history = new ClaimHistory();
		history.setClaim(claim);
		history.setOldStatus(oldStatus);
		history.setNewStatus(newStatus);
		history.setChangedBy(role);
		history.setRemarks(remarks);
		historyRepository.save(history);
	}
}