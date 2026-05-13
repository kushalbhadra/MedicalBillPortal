package com.medical.medicalbillportal.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "claim_items")
@Getter
@Setter
public class ClaimItem {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	// FIXED: was itemName — form sends items[0].itemName now
	@Column(name = "item_name")
	private String itemName;

	// Type: MEDICINE or OPERATION
	@Enumerated(EnumType.STRING)
	private ClaimItemType type;

	// Quantity
	private int quantity;

	// Unit price
	private double price;

	// Total for this line (qty x price) — calculated before save
	private Double amount;

	// ---- Medical Officer fills these ----
	// Did medical officer approve this item?
	private boolean covered;

	// Approved quantity (Medical Officer can approve partial quantity)
	private int approvedQuantity;

	// Reason for rejection if not covered
	@Column(length = 500)
	private String reason;

	// Status set by Medical Officer
	@Enumerated(EnumType.STRING)
	private ItemStatus status;

	@ManyToOne
	private Claim claim;
}