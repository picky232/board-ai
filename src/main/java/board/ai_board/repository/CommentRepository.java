package board.ai_board.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import board.ai_board.entity.Comments;
import board.ai_board.entity.Post;

@Repository
public interface CommentRepository extends JpaRepository<Comments, Long> {
    List<Comments> findByPostOrderByCreatedAtAsc(Post post);
}