package board.ai_board.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import board.ai_board.dto.CreateCommentRequest;
import board.ai_board.dto.CreatePostRequest;
import board.ai_board.dto.CreatedResponse;
import board.ai_board.dto.PostDetailResponse;
import board.ai_board.dto.PostsViewResponse;
import board.ai_board.entity.Comments;
import board.ai_board.entity.Post;
import board.ai_board.entity.Tags;
import board.ai_board.repository.CommentRepository;
import board.ai_board.repository.PostRepository;
import board.ai_board.repository.TagRepository;

@Service
public class PostService {
    private final PostRepository postRepository;
    private final CommentRepository commentRepository;
    private final TagRepository tagRepository;

    public PostService(PostRepository postRepository, CommentRepository commentRepository,
            TagRepository tagRepository) {
        this.postRepository = postRepository;
        this.commentRepository = commentRepository;
        this.tagRepository = tagRepository;
    }

    // "/api/posts" 제작. 게시글 목록 조회
    public List<PostsViewResponse> postView() {
        List<Post> posts = postRepository.findAll();
        List<PostsViewResponse> responses = new ArrayList<>();

        for (Post post : posts) {
            responses.add(new PostsViewResponse(
                    post.getPost_id(),
                    post.getTitle(),
                    post.getBody(),
                    post.getAuthor(),
                    postRepository.findTagNamesByPost(post),
                    post.getCreatedAt()));
        }
        return responses;
    }

    // "/api/posts/<id>" 제작. 게시글 상세 조회
    @Transactional(readOnly = true)
    public PostDetailResponse postDetail(Long id) {
        Post post = postRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "게시글을 찾을 수 없습니다."));

        List<Comments> savedComments = commentRepository.findByPostOrderByCreatedAtAsc(post);

        List<PostDetailResponse.CommentResponse> comments = new ArrayList<>();

        for (Comments comment : savedComments) {
            PostDetailResponse.CommentResponse response = new PostDetailResponse.CommentResponse(
                    comment.getAuthor(),
                    comment.getBody(),
                    comment.getCreatedAt());

            comments.add(response);
        }

        return new PostDetailResponse(
                post.getPost_id(),
                post.getTitle(),
                post.getBody(),
                post.getAuthor(),
                postRepository.findTagNamesByPost(post),
                comments,
                post.getCreatedAt());
    }

    // POST "/api/posts" 제작. 게시글 작성
    @Transactional
    public CreatedResponse createPost(CreatePostRequest request) {
        Set<String> tagNames = normalizeTags(request.tags());
        Post post = new Post(request.title(), request.body(), request.author());

        postRepository.save(post);
        for (String tagName : tagNames) {
            tagRepository.insertIfAbsent(tagName);
            tagRepository.linkToPost(post.getPost_id(), tagName);
        }

        return new CreatedResponse(post.getPost_id());
    }

    private Set<String> normalizeTags(List<String> tags) {
        if (tags == null) {
            return Set.of();
        }

        // 태그 처리
        Set<String> tagNames = new TreeSet<>();
        for (String tag : tags) {
            if (tag == null || tag.isBlank()) {
                continue;
            }
            String name = tag.strip();
            if (name.codePointCount(0, name.length()) > Tags.MAX_NAME_LENGTH) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "태그는 50자 이하여야 합니다.");
            }
            tagNames.add(name);
        }
        return tagNames;
    }

    // POST "/api/posts/<id>comments" 제작. 댓글 작성
    public CreatedResponse createComment(CreateCommentRequest request, Long id) {
        Post post = postRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "게시글을 찾을 수 없습니다."));

        Comments comment = new Comments(request.body(), request.author(), post);
        commentRepository.save(comment);

        CreatedResponse response = new CreatedResponse(comment.getId());
        return response;
    }

    @Transactional(readOnly = true)
    public List<PostsViewResponse> searchPosts(String keyward, String tag, LocalDate startDate, LocalDate endDate) {
        List<Post> posts = postRepository.searchPosts(
                keyward, tag,
                startDate == null ? null : startDate.atStartOfDay(),
                endDate == null ? null : endDate.plusDays(1).atStartOfDay());
        List<PostsViewResponse> responses = new ArrayList<>();

        for (Post post : posts) {
            responses.add(new PostsViewResponse(post.getPost_id(), post.getTitle(), post.getBody(), 
            post.getAuthor(), postRepository.findTagNamesByPost(post), post.getCreatedAt()));
        }

        return responses;
    }
}
