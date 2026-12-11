package com.jungle.board.api.seed;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.jungle.board.core.post.Comment;
import com.jungle.board.core.post.CommentRepository;
import com.jungle.board.core.post.Post;
import com.jungle.board.core.post.PostRepository;
import java.io.IOException;
import java.io.InputStream;
import java.time.OffsetDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * 로컬 개발용 seed 입력. app.seed.enabled=true이고 게시글이 하나도 없을 때만 동작한다.
 * 작성일을 seed 값 그대로 넣어야 해서 PostService 대신 저장소를 직접 쓴다.
 */
@Component // Spring이 객체를 만들어 관리
// 설정값 app.seed.enabled가 true일 때만 이 클래스를 등록 (local 프로필에서만 켜짐)
@ConditionalOnBooleanProperty("app.seed.enabled")
// ApplicationRunner = 서버가 다 뜬 직후 run()을 한 번 실행
public class SeedLoader implements ApplicationRunner {

	// 로그 출력용 (서버 콘솔에 메시지 찍기)
	private static final Logger log = LoggerFactory.getLogger(SeedLoader.class);

	// 글 저장 담당
	private final PostRepository posts;
	// 댓글 저장 담당
	private final CommentRepository comments;
	// JSON 문자열 → Java 객체 변환기
	private final JsonMapper jsonMapper;

	// 생성자 주입: Spring이 Repository와 JSON 변환기를 넣어 줌
	public SeedLoader(PostRepository posts, CommentRepository comments, JsonMapper jsonMapper) {
		this.posts = posts;
		this.comments = comments;
		this.jsonMapper = jsonMapper;
	}

	// @Override = 부모(ApplicationRunner)의 run()을 내가 구현한다는 표시 (이름이 틀리면 컴파일 오류로 알려 줌)
	@Override
	@Transactional // 전부 저장되거나, 중간에 실패하면 전부 취소
	public void run(ApplicationArguments args) throws IOException {
		// 글이 이미 있으면 중복으로 넣지 않음
		if (posts.count() > 0) {
			// 콘솔에 건너뛴다고 알리고 종료
			log.info("게시글이 이미 있어서 seed를 건너뜁니다.");
			return;
		}
		// resources/seed/posts.json을 읽어 SeedPost 목록으로 변환 (try로 파일을 자동으로 닫음)
		List<SeedPost> seeds;
		try (InputStream in = new ClassPathResource("seed/posts.json").getInputStream()) {
			// TypeReference = "List<SeedPost>로 바꿔라"라고 타입을 알려 주는 것
			seeds = jsonMapper.readValue(in, new TypeReference<>() {
			});
		}
		// 글을 먼저 저장해야 id가 생기고, 그 id로 댓글을 저장
		for (SeedPost seed : seeds) {
			// 글 저장 (save가 id가 채워진 Post를 돌려줌)
			Post post = posts.save(new Post(seed.title(), seed.body(), seed.author(), seed.tags(),
					seed.createdAt().toInstant()));
			for (SeedComment c : seed.comments()) {
				// 방금 저장한 글의 id로 댓글 저장
				comments.save(new Comment(post.getId(), c.author(), c.body(), c.createdAt().toInstant()));
			}
		}
		// 몇 개 넣었는지 콘솔에 출력 ({}에 개수가 들어감)
		log.info("seed 게시글 {}개를 넣었습니다.", seeds.size());
	}

	// posts.json 한 항목의 모양. JSON의 created_at 키를 createdAt 필드에 연결
	record SeedPost(String title, String body, String author, List<String> tags,
			@JsonProperty("created_at") OffsetDateTime createdAt, List<SeedComment> comments) {
	}

	// posts.json 안 댓글 한 개의 모양
	record SeedComment(String author, String body, @JsonProperty("created_at") OffsetDateTime createdAt) {
	}
}
