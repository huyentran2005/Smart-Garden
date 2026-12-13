package com.smartgarden.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.Getter;

import java.time.Instant;

@Entity
@Getter
public class Garden {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@Column(nullable = false)
	private Long ownerId;
	@Column(nullable = false, length = 100)
	private String name;
	@Column(nullable = false)
	private Instant createdAt;

	protected Garden() {}

	public Garden(Long ownerId, String name, Instant createdAt) {
		this.ownerId = ownerId;
		this.name = name;
		this.createdAt = createdAt;
	}
}
