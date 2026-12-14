package com.jungle.board;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * 서버의 시작점. Flask의 app.py에서 app = Flask(...) 하고 app.run() 하는 역할.
 *
 * @SpringBootApplication 이 붙으면 Spring이 서버를 켤 때 다음을 자동으로 한다.
 *                        1. 이 클래스가 있는 패키지(com.jungle.board)와 그 아래 패키지를 전부 훑어서
 *                        @RestController, @Service, @Repository(JpaRepository)
 *                        같은 표시가 붙은 클래스를 찾는다.
 *                        2. 찾은 클래스의 객체를 하나씩 만들고(= 빈 Bean), 생성자에 필요한 객체를 넣어 준다(=
 *                        의존성 주입).
 *                        예: PostController(PostService) ←
 *                        PostService(PostRepository, CommentRepository)
 *                        3. build.gradle에 있는 라이브러리를 보고 웹 서버(Tomcat, 8080 포트),
 *                        DB 연결, Flyway, JPA를 설정한다.
 */
@SpringBootApplication
@EnableAsync // @Async가 붙은 메서드를 별도 스레드에서 실행 (새 글 색인이 응답을 늦추지 않게)
public class ApiServerApplication {

	// Java 프로그램의 시작 함수. 여기서 Spring을 켜면 위 1~3이 실행되고 서버가 요청을 기다린다.
	public static void main(String[] args) {
		SpringApplication.run(ApiServerApplication.class, args);
	}

}
