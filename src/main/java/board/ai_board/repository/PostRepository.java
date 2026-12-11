package board.ai_board.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import board.ai_board.entity.Post;

@Repository
public interface PostRepository extends JpaRepository<Post, Long> {
    @Query("""
    select link.tags.name
    from post_tags link
    where link.post = :post
    order by link.tags.name
    """)
    List<String> findTagNamesByPost(@Param("post") Post post);
}
