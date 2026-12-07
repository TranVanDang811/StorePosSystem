package com.possystem.backend.ai.repository;

import com.possystem.backend.ai.entity.AiMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface AiMessageRepository extends JpaRepository<AiMessage, String> {

    List<AiMessage> findByConversation_IdOrderByCreatedAtAsc(String conversationId);

    long countByConversation_Id(String conversationId);

    @Query("SELECT m.conversation.id, COUNT(m) FROM AiMessage m WHERE m.conversation.id IN :convIds GROUP BY m.conversation.id")
    List<Object[]> countGroupedByConversationIds(@Param("convIds") Collection<String> convIds);
}
