package com.diasec.diasec_backend.service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.ibatis.annotations.Param;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.diasec.diasec_backend.dao.ReviewMapper;
import com.diasec.diasec_backend.util.ImageUtil;
import com.diasec.diasec_backend.vo.ReviewVo;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ReviewService {
    @Autowired
    private final ReviewMapper reviewMapper;
    private final ImageUtil imageUtil;

    // 리뷰 작성 부분 목록 가져오기
    public List<ReviewVo> getEligibleReviews(String id) {
        return reviewMapper.getEligibleReviews(id);
    }

    public List<ReviewVo> getEligibleReviewsByGuestOid(Long oid) {
        return reviewMapper.getEligibleReviewsByGuestOid(oid);
    }

    public boolean isGuestItemReviewable(Long oid, int itemId, Long pid) {
        return reviewMapper.countGuestReviewableItem(oid, itemId, pid) > 0;
    }

    // 리뷰 작성
    public void insertReview(ReviewVo review){
        reviewMapper.insertReview(review);
    }

    public boolean existsReviewByItemId(int itemId) {
        return reviewMapper.countReviewByItemId(itemId) > 0;
    }

    // 같은 주문에 이미 리뷰가 있으면 false. 동시에 두 건이 들어와도 한 건만 true.
    public boolean isFirstReviewOnOrder(Long oid) {
        if (oid == null) return false;
        if (reviewMapper.lockOrder(oid) == null) return false;
        return reviewMapper.countReviewsByOid(oid) == 0;
    }

    public void insertReviewImage(@Param("rid") Long rid, @Param("url") String url) {
        reviewMapper.insertReviewImage(rid, url);
    }

    private static final int MAX_REVIEW_IMAGES = 5;
    private static final long MAX_REVIEW_IMAGE_BYTES = 10L * 1024 * 1024;

    public void deleteReviewImage(Long rid, String url) {
        if (rid == null || url == null || url.isBlank()) {
            throw new IllegalArgumentException("이미지 정보가 없습니다.");
        }
        List<String> urls = reviewMapper.getImageUrlsByRid(rid);
        if (urls == null || !urls.contains(url)) {
            throw new IllegalArgumentException("해당 후기의 이미지가 아닙니다.");
        }
        imageUtil.deleteImage(url);
        reviewMapper.deleteReviewImage(rid, url);
    }

    public List<String> addReviewImages(Long rid, List<MultipartFile> files) throws IOException {
        if (rid == null) {
            throw new IllegalArgumentException("후기 번호가 없습니다.");
        }
        if (files == null || files.isEmpty()) {
            throw new IllegalArgumentException("추가할 이미지가 없습니다.");
        }

        List<MultipartFile> accepted = new ArrayList<>();
        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) continue;
            if (file.getSize() > MAX_REVIEW_IMAGE_BYTES) {
                throw new IllegalArgumentException("각 이미지는 10MB 이하만 등록할 수 있습니다.");
            }
            accepted.add(file);
        }

        List<String> existing = reviewMapper.getImageUrlsByRid(rid);
        int current = existing == null ? 0 : existing.size();
        if (current + accepted.size() > MAX_REVIEW_IMAGES) {
            throw new IllegalArgumentException("이미지는 최대 5장까지 등록할 수 있습니다.");
        }

        List<String> saved = new ArrayList<>();
        for (MultipartFile file : accepted) {
            String imageUrl = imageUtil.saveImage(file, "review");
            reviewMapper.insertReviewImage(rid, imageUrl);
            saved.add(imageUrl);
        }

        if (saved.isEmpty()) {
            throw new IllegalArgumentException("추가할 이미지가 없습니다.");
        }
        return saved;
    }

    // 리뷰 가져오기
    public List<ReviewVo> getReviewsByPid(int pid) {
        return reviewMapper.getReviewsByPid(pid);
    }

    // 리뷰 전체 가져오기
    public List<ReviewVo> getAllReviews() {
        return reviewMapper.getAllReviews();
    }

    public List<ReviewVo> getAllReviewsAdmin() {
        return reviewMapper.getAllReviewsAdmin();
    }

    // 최근 리뷰 20개 불러오기
    public List<ReviewVo> getRecentReviews(int limit) {
        return reviewMapper.getRecentReviews(limit);
    }

    public java.util.Map<String, Object> getPublicReviewStats() {
        java.util.Map<String, Object> stats = reviewMapper.getPublicReviewStats();
        if (stats == null) {
            return java.util.Map.of("count", 0, "avgRating", 0);
        }
        return stats;
    }

    public void setReviewHidden(Long rid, boolean hidden) {
        reviewMapper.updateReviewHidden(rid, hidden);
    }

    public void deleteReview(Long rid) {
        List<String> urls = reviewMapper.getImageUrlsByRid(rid);

        if (urls != null) {
            for (String url : urls) {
                imageUtil.deleteImage(url);
            }
        }

        reviewMapper.deleteReviewImages(rid);
        reviewMapper.deleteReview(rid);
    }
}
