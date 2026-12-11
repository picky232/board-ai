package board.ai_board.entity;

import java.io.Serializable;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;

/**
 * Serializable은 자바 객체를 바이트로 변환하는 직렬화의 대상임을 표시한다.
 * 이 매핑에서 엔티티 자체를 복합 키를 표현하는 객체로 사용한다.
 */
@Entity
@Table(name = "post_tags")
@Getter
public class post_tags implements Serializable {
    @Id
    @ManyToOne(optional = false)
    @JoinColumn(name="post_id", nullable = false)
    private Post post;

    @Id
    @ManyToOne(optional = false)
    @JoinColumn(name="tag_id", nullable = false)
    private Tags tags;
}
