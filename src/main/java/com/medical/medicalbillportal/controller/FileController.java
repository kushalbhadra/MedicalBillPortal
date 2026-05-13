package com.medical.medicalbillportal.controller;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;

import com.medical.medicalbillportal.entity.Claim;
import com.medical.medicalbillportal.entity.ClaimReport;
import com.medical.medicalbillportal.repository.ClaimReportRepository;
import com.medical.medicalbillportal.service.ClaimService;

@Controller
@RequestMapping("/files")
public class FileController {

	@Autowired
	private ClaimService claimService;
	@Autowired
	private ClaimReportRepository reportRepository;

	private static final String BILL_DIR = "uploads/bills/";
	private static final String REPORT_DIR = "uploads/reports/";

	// ── VIEW BILL (inline in browser) ───────────────────────────
	@GetMapping("/view/{claimId}")
	public ResponseEntity<ByteArrayResource> viewBill(@PathVariable Long claimId) throws IOException {
		return serveFile(claimId, true, false);
	}

	// ── DOWNLOAD BILL ────────────────────────────────────────────
	@GetMapping("/download/{claimId}")
	public ResponseEntity<ByteArrayResource> downloadBill(@PathVariable Long claimId) throws IOException {
		return serveFile(claimId, false, false);
	}

	// ── VIEW REPORT (first report for the claim) ─────────────────
	@GetMapping("/report/view/{claimId}")
	public ResponseEntity<ByteArrayResource> viewReport(@PathVariable Long claimId) throws IOException {
		return serveReport(claimId, true);
	}

	// ── DOWNLOAD REPORT (first report) ──────────────────────────
	@GetMapping("/report/download/{claimId}")
	public ResponseEntity<ByteArrayResource> downloadReport(@PathVariable Long claimId) throws IOException {
		return serveReport(claimId, false);
	}

	// ── VIEW SPECIFIC REPORT BY REPORT ID ────────────────────────
	@GetMapping("/report/view-by-id/{reportId}")
	public ResponseEntity<ByteArrayResource> viewReportById(@PathVariable Long reportId) throws IOException {
		ClaimReport report = reportRepository.findById(reportId).orElse(null);
		if (report == null)
			return ResponseEntity.notFound().build();
		return serveReportFile(report, true);
	}

	// ── DOWNLOAD SPECIFIC REPORT BY REPORT ID ────────────────────
	@GetMapping("/report/download-by-id/{reportId}")
	public ResponseEntity<ByteArrayResource> downloadReportById(@PathVariable Long reportId) throws IOException {
		ClaimReport report = reportRepository.findById(reportId).orElse(null);
		if (report == null)
			return ResponseEntity.notFound().build();
		return serveReportFile(report, false);
	}

	// ── PRIVATE HELPERS ──────────────────────────────────────────
	private ResponseEntity<ByteArrayResource> serveFile(Long claimId, boolean inline, boolean isReport)
			throws IOException {
		Claim claim = claimService.getClaimById(claimId);
		if (claim == null || claim.getBillPath() == null) {
			return ResponseEntity.notFound().build();
		}
		Path path = Paths.get(BILL_DIR + claim.getBillPath());
		if (!Files.exists(path))
			return ResponseEntity.notFound().build();

		byte[] data = Files.readAllBytes(path);
		String contentType = Files.probeContentType(path);
		if (contentType == null)
			contentType = "application/octet-stream";

		String disposition = (inline ? "inline" : "attachment") + "; filename=\"" + path.getFileName() + "\"";

		return ResponseEntity.ok().contentType(MediaType.parseMediaType(contentType))
				.header(HttpHeaders.CONTENT_DISPOSITION, disposition).body(new ByteArrayResource(data));
	}

	private ResponseEntity<ByteArrayResource> serveReport(Long claimId, boolean inline) throws IOException {
		Claim claim = claimService.getClaimById(claimId);
		if (claim == null)
			return ResponseEntity.notFound().build();

		List<ClaimReport> reports = reportRepository.findByClaimOrderByUploadedAtAsc(claim);
		if (reports.isEmpty())
			return ResponseEntity.notFound().build();

		// Serve first report — for multiple reports use viewReportById
		return serveReportFile(reports.get(0), inline);
	}

	private ResponseEntity<ByteArrayResource> serveReportFile(ClaimReport report, boolean inline) throws IOException {
		Path path = Paths.get(REPORT_DIR + report.getFileName());
		if (!Files.exists(path))
			return ResponseEntity.notFound().build();

		byte[] data = Files.readAllBytes(path);
		String contentType = report.getFileType() != null ? report.getFileType() : Files.probeContentType(path);
		if (contentType == null)
			contentType = "application/octet-stream";

		String disposition = (inline ? "inline" : "attachment") + "; filename=\"" + report.getOriginalName() + "\"";

		return ResponseEntity.ok().contentType(MediaType.parseMediaType(contentType))
				.header(HttpHeaders.CONTENT_DISPOSITION, disposition).body(new ByteArrayResource(data));
	}
}