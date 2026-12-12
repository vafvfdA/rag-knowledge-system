package com.yizhaoqi.smartpai.repository;
import com.yizhaoqi.smartpai.model.AppToolCall;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface AppToolCallRepository extends JpaRepository<AppToolCall,String> {
    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update AppToolCall c set c.checkedAt=:time where c.id=:id")
    void touch(@org.springframework.data.repository.query.Param("id") String id,
            @org.springframework.data.repository.query.Param("time") java.time.Instant time);
    Optional<AppToolCall> findFirstByReuseKeyAndRetiredFalseOrderByCreatedAtDesc(String key);
    List<AppToolCall> findTop100ByStateInOrderByCheckedAtAsc(Collection<String> states);
    List<AppToolCall> findTop100ByUserIdAndStateInOrderByCreatedAtDesc(String user,Collection<String> states);
}
