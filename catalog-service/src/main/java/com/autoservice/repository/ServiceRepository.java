package com.autoservice.repository;

import com.autoservice.entity.ServiceItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;

public interface ServiceRepository extends JpaRepository<ServiceItem, Long> {
    java.util.List<ServiceItem> findByIdGreaterThanOrderByIdAsc(long id, org.springframework.data.domain.Pageable page);
    java.util.Optional<ServiceItem> findByCode(String code);
    @Query("select max(s.price) from ServiceItem s")
    BigDecimal findMaxPrice();

    @Query("select max(s.durationMinutes) from ServiceItem s")
    Integer findMaxDuration();
}
