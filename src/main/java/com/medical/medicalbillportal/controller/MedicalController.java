package com.medical.medicalbillportal.controller;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.medical.medicalbillportal.entity.Claim;
import com.medical.medicalbillportal.entity.ClaimItem;
import com.medical.medicalbillportal.repository.ClaimHistoryRepository;
import com.medical.medicalbillportal.service.ClaimService;

@Controller
@RequestMapping("/medical")
public class MedicalController {

	@Autowired
	private ClaimService claimService;
	@Autowired
	private ClaimHistoryRepository historyRepository;

	@GetMapping("/dashboard")
	public String dashboard(Model model) {

		// Pending review
		model.addAttribute("claims", claimService.getClaimsByStatus("RECEPTION_VERIFIED"));

		// Rejected — can be sent back to reception
		model.addAttribute("rejectedClaims", claimService.getClaimsByStatus("MEDICAL_REJECTED"));

		// Returned from Finance
		List<Claim> financeReturned = claimService.getClaimsByStatus("MEDICAL_APPROVED").stream()
				.filter(c -> c.getRemarks() != null && c.getRemarks().contains("Returned by Finance")).toList();
		model.addAttribute("financeReturnedClaims", financeReturned);

		// Today stats
		LocalDateTime start = LocalDateTime.now().toLocalDate().atStartOfDay();
		LocalDateTime end = start.plusDays(1);
		model.addAttribute("todayApproved",
				historyRepository.countByRoleAndStatusToday("MEDICAL", "MEDICAL_APPROVED", start, end));
		model.addAttribute("todayRejected",
				historyRepository.countByRoleAndStatusToday("MEDICAL", "MEDICAL_REJECTED", start, end));
		model.addAttribute("todaySentBack",
				historyRepository.countByRoleAndStatusToday("MEDICAL", "SUBMITTED", start, end));

		// LIFETIME STATS — for clickable modals
		model.addAttribute("lifetimeApproved",
				historyRepository.findByChangedByAndNewStatus("MEDICAL", "MEDICAL_APPROVED"));
		model.addAttribute("lifetimeRejected",
				historyRepository.findByChangedByAndNewStatus("MEDICAL", "MEDICAL_REJECTED"));
		model.addAttribute("lifetimeSentBack", historyRepository.findByChangedByAndNewStatus("MEDICAL", "SUBMITTED"));

		// All medical activity
		model.addAttribute("allHistory", historyRepository.findByChangedByOrderByChangedAtDesc("MEDICAL"));

		return "medical-dashboard";
	}

	// ── Simple approve (whole claim, amount typed manually) ──────
	@PostMapping("/approve/{id}")
	public String approveClaim(@PathVariable Long id, @RequestParam Double approvedAmount, @RequestParam String remarks,
			RedirectAttributes ra) {
		try {
			claimService.approveClaim(id, approvedAmount, remarks);
			ra.addFlashAttribute("success", "Claim approved and sent to Finance.");
		} catch (Exception e) {
			ra.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/medical/dashboard";
	}

	// ── NEW: Item-level review ────────────────────────────────────
	// Medical officer submits per-item covered checkbox + reason
	@PostMapping("/review/{id}")
	public String reviewItems(@PathVariable Long id, @RequestParam Map<String, String> params,
			@RequestParam(required = false) String overallRemarks, RedirectAttributes ra) {
		try {
			Claim claim = claimService.getClaimById(id);
			if (claim == null) {
				ra.addFlashAttribute("error", "Claim not found.");
				return "redirect:/medical/dashboard";
			}

			List<ClaimItem> items = claim.getItems();
			if (items == null || items.isEmpty()) {
				// No items saved — fall back to simple approve
				ra.addFlashAttribute("error", "This claim has no item details. Use simple approve instead.");
				return "redirect:/medical/dashboard";
			}

			// Read covered[] and reason[] from form params
			// Form sends: covered__{itemId} = "on" if checked
			// reason__{itemId} = "Not in policy"
			for (ClaimItem item : items) {
				String coveredKey = "covered_" + item.getId();
				String reasonKey = "reason_" + item.getId();

				boolean covered = params.containsKey(coveredKey);
				String reason = params.getOrDefault(reasonKey, "");

				item.setCovered(covered);
				item.setReason(reason);
			}

			claimService.processMedicalItems(id, items, overallRemarks);
			ra.addFlashAttribute("success", "Medical review submitted. Approved amount calculated from items.");

		} catch (Exception e) {
			ra.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/medical/dashboard";
	}

	// ── Reject whole claim ───────────────────────────────────────
	@PostMapping("/reject/{id}")
	public String rejectClaim(@PathVariable Long id, @RequestParam String remarks, RedirectAttributes ra) {
		try {
			claimService.rejectClaim(id, remarks);
			ra.addFlashAttribute("success", "Claim rejected.");
		} catch (Exception e) {
			ra.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/medical/dashboard";
	}

	// ── Send back to reception ───────────────────────────────────
	@PostMapping("/send-back/{id}")
	public String sendBack(@PathVariable Long id, @RequestParam(required = false) String sendBackReason,
			RedirectAttributes ra) {
		try {
			claimService.rollbackClaim(id, "MEDICAL", sendBackReason);
			ra.addFlashAttribute("info", "Claim returned to Reception.");
		} catch (Exception e) {
			ra.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/medical/dashboard";
	}
}