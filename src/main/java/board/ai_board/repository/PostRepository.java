package board.ai_board.repository;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import board.ai_board.entity.Post;

public interface PostRepository extends JpaRepository<Post, Long> {
    @Query("""
            select link.tags.name
            from post_tags link
            where link.post = :post
            order by link.tags.name
            """)
    List<String> findTagNamesByPost(@Param("post") Post post);

    /* 키워드, 태그, 기간을 입력받아 조건에 맞는 게시글을 반환 */
    @Query("""
            SELECT p FROM Post p
            WHERE (:keyword IS NULL
                OR p.title LIKE CONCAT('%', :keyword, '%')
                OR p.body LIKE CONCAT('%', :keyword, '%'))
            AND (:tag IS NULL OR EXISTS (
                SELECT 1 FROM post_tags link
                WHERE link.post = p
                AND link.tags.name = :tag
            ))
            AND (:startDate IS NULL OR p.createdAt >= :startDate)
            AND (:endDate IS NULL OR p.createdAt < :endDate)
            ORDER BY p.createdAt DESC
            """)
    List<Post> searchPosts(
            @Param("keyword") String keyword,
            @Param("tag") String tag,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate);
}
