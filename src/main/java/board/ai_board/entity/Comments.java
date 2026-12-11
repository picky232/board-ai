package board.ai_board.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;

@Entity
@Table(name = "comments")
@Getter
public class Comments {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String body;
    
    @Column(nullable = false, length = 50)
    private String author;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
     
    @ManyToOne(optional = false)
    @JoinColumn(name="post_id", nullable = false)
    private Post post;

    protected Comments() {}

    public Comments(String body, String author, Post post) {
        this.body = body;
        this.author = author;
        this.post = post;
        this.createdAt = LocalDateTime.now();
    }
}
