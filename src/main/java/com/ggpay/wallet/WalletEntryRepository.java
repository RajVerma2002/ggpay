package com.ggpay.wallet;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WalletEntryRepository extends JpaRepository<WalletEntry, Long> {

    Page<WalletEntry> findByMemberIdOrderByIdDesc(Long memberId, Pageable pageable);

    Optional<WalletEntry> findByMemberIdAndTypeAndReference(Long memberId, WalletEntry.Type type, String reference);
}
