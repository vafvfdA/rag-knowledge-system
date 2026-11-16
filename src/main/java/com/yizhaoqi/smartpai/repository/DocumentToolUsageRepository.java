package com.yizhaoqi.smartpai.repository;
import com.yizhaoqi.smartpai.model.DocumentToolUsage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
public interface DocumentToolUsageRepository extends JpaRepository<DocumentToolUsage,String> {
    Page<DocumentToolUsage> findByUserIdOrderByCreatedAtDesc(String userId, Pageable page);
    java.util.List<DocumentToolUsage> findTop100BySettledFalseOrderByCreatedAtAsc();
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select u from DocumentToolUsage u where u.id=?1")
    java.util.Optional<DocumentToolUsage> lockById(String id);
}
