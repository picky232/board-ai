package board.ai_board.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;

@Entity
@Getter
@Table(name = "post_chunk_embeddings",
uniqueConstraints = @UniqueConstraint(columnNames = {"post_id", "chunk_index"}))
public class PostChunkEmbedding {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "post_id", nullable = false)
    private Long postId;

    @Column(name = "chunk_index", nullable = false)
    private int chunkIndex;

    @Column(nullable = false, length = 50)
    private String title;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String chunkText;

    @Column(nullable = false, columnDefinition = "LONGTEXT")
    private String embeddingJson;

    protected PostChunkEmbedding() {}

    public PostChunkEmbedding(Long postId, int chunkIndex, String title,
            String chunkText, String embeddingJson) {
        this.postId = postId;
        this.chunkIndex = chunkIndex;
        this.title = title;
        this.chunkText = chunkText;
        this.embeddingJson = embeddingJson;
    }
}
