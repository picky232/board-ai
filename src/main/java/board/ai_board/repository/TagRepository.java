package board.ai_board.repository;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import board.ai_board.entity.Tags;

public interface TagRepository extends Repository<Tags, Long> {
    @Modifying
    @Query(value = """
            INSERT INTO tags (name) VALUES (:name)
            ON DUPLICATE KEY UPDATE tag_id = tags.tag_id
            """, nativeQuery = true)
    void insertIfAbsent(@Param("name") String name);

    @Modifying
    @Query(value = """
            INSERT INTO post_tags (post_id, tag_id)
            SELECT :postId, tag_id FROM tags WHERE name = :name
            ON DUPLICATE KEY UPDATE post_id = post_tags.post_id
            """, nativeQuery = true)
    void linkToPost(@Param("postId") Long postId, @Param("name") String name);
}
