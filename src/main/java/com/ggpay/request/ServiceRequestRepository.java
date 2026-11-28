package com.ggpay.request;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ServiceRequestRepository extends JpaRepository<ServiceRequest, Long> {

    boolean existsByReference(String reference);

    Page<ServiceRequest> findAllByOrderByCreatedAtDesc(Pageable pageable);

    Page<ServiceRequest> findByStatusOrderByCreatedAtDesc(ServiceRequest.Status status, Pageable pageable);

    long countByStatus(ServiceRequest.Status status);
}
