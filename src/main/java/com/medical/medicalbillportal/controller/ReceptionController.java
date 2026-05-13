package com.medical.medicalbillportal.controller;

import java.time.LocalDateTime;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.medical.medicalbillportal.repository.ClaimHistoryRepository;
import com.medical.medicalbillportal.service.ClaimService;

@Controller
@RequestMapping("/reception")
public class ReceptionController {

	@Autowired
	private ClaimService claimService;
	@Autowired
	private ClaimHistoryRepository historyRepository;

	@GetMapping("/dashboard")
	public String dashboard(Model model) {

		// Fresh submissions
		var allSubmitted = claimService.getClaimsByStatus("SUBMITTED");
		model.addAttribute("claims", allSubmitted.stream()
				.filter(c -> c.getRemarks() == null || !c.getRemarks().contains("Returned by Medical")).toList());

		// Returned by medical
		model.addAttribute("returnedClaims", allSubmitted.stream()
				.filter(c -> c.getRemarks() != null && c.getRemarks().contains("Returned by Medical")).toList());

		// Today stats
		LocalDateTime start = LocalDateTime.now().toLocalDate().atStartOfDay();
		LocalDateTime end = start.plusDays(1);
		model.addAttribute("todayVerified",
				historyRepository.countByRoleAndStatusToday("RECEPTION", "RECEPTION_VERIFIED", start, end));
		model.addAttribute("todayRejected",
				historyRepository.countByRoleAndStatusToday("RECEPTION", "RECEPTION_REJECTED", start, end));
		model.addAttribute("todayReturned",
				historyRepository.countByRoleAndStatusToday("MEDICAL", "SUBMITTED", start, end));

		// LIFETIME STATS — for clickable modals
		model.addAttribute("lifetimeVerified",
				historyRepository.findByChangedByAndNewStatus("RECEPTION", "RECEPTION_VERIFIED"));
		model.addAttribute("lifetimeRejected",
				historyRepository.findByChangedByAndNewStatus("RECEPTION", "RECEPTION_REJECTED"));

		// Total claims ever received by reception
		// = all history entries where role=RECEPTION
		model.addAttribute("allReceptionHistory", historyRepository.findByChangedByOrderByChangedAtDesc("RECEPTION"));

		// All reception activity
		model.addAttribute("allHistory", historyRepository.findByChangedByOrderByChangedAtDesc("RECEPTION"));

		return "reception-dashboard";
	}

	@PostMapping("/verify/{id}")
	public String verifyClaim(@PathVariable Long id, @RequestParam boolean received,
			@RequestParam(required = false) String remarks, RedirectAttributes ra) {
		try {
			claimService.verifyClaim(id, received, remarks);
			ra.addFlashAttribute("success", received ? "Claim verified and forwarded to Medical." : "Claim rejected.");
		} catch (RuntimeException ex) {
			ra.addFlashAttribute("error", ex.getMessage());
		}
		return "redirect:/reception/dashboard";
	}
}