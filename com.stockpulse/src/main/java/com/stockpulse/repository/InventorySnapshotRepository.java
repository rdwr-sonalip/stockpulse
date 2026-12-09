package com.stockpulse.repository;

import com.stockpulse.domain.inventory.InventorySnapshot;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InventorySnapshotRepository extends JpaRepository<InventorySnapshot, String> {}
