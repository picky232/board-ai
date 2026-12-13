package board.ai_board.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import board.ai_board.entity.PostChunkEmbedding;

public interface PostChunkEmbeddingRepository
        extends JpaRepository<PostChunkEmbedding, Long> {

        // 해당 글의 저장된 청크를 교체
        @Modifying
        @Query("delete from PostChunkEmbedding c where c.postId = :postId")
        void deleteChunks(@Param("postId") Long postId);
}
