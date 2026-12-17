package board.ai_board.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import board.ai_board.entity.PostChunkEmbedding;

public interface PostChunkEmbeddingRepository
        extends JpaRepository<PostChunkEmbedding, Long> {

    @Query("""
            select p.post_id from Post p
            where not exists (
                select 1 from PostChunkEmbedding c where c.postId = p.post_id
            )
            order by p.post_id
            """)
    List<Long> findUnindexedPostIds();

    @Query("select p.post_id from Post p order by p.post_id")
    List<Long> findAllPostIds();

    @Modifying
    @Query("delete from PostChunkEmbedding c where c.postId = :postId")
    void deleteChunks(@Param("postId") Long postId);
}
