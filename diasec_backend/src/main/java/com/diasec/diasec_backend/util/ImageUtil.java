package com.diasec.diasec_backend.util;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

@Component
public class ImageUtil {

    @Value("${file.upload.dir}")
    private String uploadDir;

    @Value("${file.access.url}")
    private String accessUrl;

    private static final long MAX_CUSTOM_FRAME_BYTES = 50L * 1024 * 1024;
    private static final Set<String> CUSTOM_FRAME_EXT = Set.of("jpg", "jpeg", "png", "heic", "heif");

    public void assertCustomFrameImage(MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IOException("파일이 비어 있습니다.");
        }
        if (file.getSize() > MAX_CUSTOM_FRAME_BYTES) {
            throw new IOException("50MB를 초과한 파일입니다.");
        }

        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1);
        if (!CUSTOM_FRAME_EXT.contains(ext)) {
            throw new IOException("jpg, png, heic, heif만 업로드할 수 있습니다.");
        }

        try (InputStream in = file.getInputStream()) {
            byte[] head = in.readNBytes(32);
            if (!isImageHeader(ext, head)) {
                throw new IOException("이미지 파일이 아닙니다.");
            }
        }
    }

    private boolean isImageHeader(String ext, byte[] head) {
        if (head.length < 12) return false;
        if (ext.equals("jpg") || ext.equals("jpeg")) {
            return (head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xD8 && (head[2] & 0xFF) == 0xFF;
        }
        if (ext.equals("png")) {
            return (head[0] & 0xFF) == 0x89 && head[1] == 0x50 && head[2] == 0x4E && head[3] == 0x47;
        }
        if (head[4] != 'f' || head[5] != 't' || head[6] != 'y' || head[7] != 'p') return false;
        String brand = new String(head, 8, 4, java.nio.charset.StandardCharsets.US_ASCII).toLowerCase();
        return Set.of("heic", "heix", "hevc", "hevx", "heim", "heis", "avci", "mif1", "msf1").contains(brand);
    }

    public String saveImage(MultipartFile file, String subDir) throws IOException {
    // 파일 이름 유효성 확인
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || originalFilename.isEmpty()) {
            throw new IOException("파일 이름이 비어 있습니다.");
        }

        // 파일명 안전하게 처리 (공백 => 언더스코어, 특수문자 제거)
        String safeFilename = originalFilename
            .replaceAll(" ", "_")
            .replaceAll("[^a-zA-Z0-9가-힣._-]","")
            .replace("..", "");
        
        // UUID 추가
        String finalFilename = UUID.randomUUID() + "_" + safeFilename;

        // 서브 디렉토리 포함 저장 경로
        File folder = new File(uploadDir + "/" + subDir);
        if (!folder.exists()) folder.mkdirs();

        // 저장 경로 구성
        File saveFile = new File(folder, finalFilename);
        file.transferTo(saveFile);

        // 접근 가능한 URL 반환
        return accessUrl + "/" + subDir + "/" + finalFilename;
    }

    // base64 전용 메서드 ( png 이미지 / 맞춤 액자 )
    public String saveBase64Image(String base64Data, String extension, String subDir) throws IOException {
        // 파일명 생성
        String finalFilename = UUID.randomUUID() + "." + extension;

        // 폴더 경로 준비
        File folder = new File(uploadDir + "/" + subDir);
        if (!folder.exists()) folder.mkdirs();

        // 저장 경로 구성
        File saveFile = new File(folder, finalFilename);

        base64Data = base64Data.replaceAll("\\s", "");

        // base -> byte[]
        byte[] imageBytes = Base64.getDecoder().decode(base64Data);
        try (OutputStream os = new FileOutputStream(saveFile)) {
            os.write(imageBytes);
        }

        // 접근 가능한 URL 반환
        return accessUrl + "/" + subDir + "/" + finalFilename;
    }

    // 업로드 URL을 디스크 파일로 변환. 업로드 폴더 밖이면 null
    public File resolveUploadFile(String url) {
        try {
            if (url == null || accessUrl == null || !url.startsWith(accessUrl)) {
                return null;
            }
            String relative = url.substring(accessUrl.length());
            if (relative.contains("..")) return null;
            while (relative.startsWith("/") || relative.startsWith("\\")) {
                relative = relative.substring(1);
            }
            
            File base = new File(uploadDir).getCanonicalFile();
            File file = new File(base, relative).getCanonicalFile();
            String basePath = base.getPath();
            if (!basePath.endsWith(File.separator)) basePath += File.separator;
            if (!file.getPath().startsWith(basePath)) return null;
            return file;
        } catch (IOException e) {
            return null;
        }
    }

    // 실제 이미지 삭제
    public void deleteImage(String url) {
        try {
            // URL에서 실제 파일 경로 추출
            File file = resolveUploadFile(url);
            if (file != null && file.isFile()) {
                file.delete();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    // 맞춤액자 이미지 임시 생성 -> 영구 저장 이동
    public String commitTmpCustomFrameUrl(String tmpUrl) throws IOException {
        if (tmpUrl == null || tmpUrl.isBlank()) return null;

        // 이미 final이면 그대로
        if (tmpUrl.contains("/uploads/customFrames/")) return tmpUrl;

        // tmp URL만 허용
        String tmpPrefix = accessUrl + "/tmp/customFrames/";
        if (!tmpUrl.startsWith(tmpPrefix)) {
            return tmpUrl;
        }

        String filename = tmpUrl.substring(tmpPrefix.length());
        if (filename.contains("..") || filename.contains("/") || filename.contains("\\")) {
            throw new IOException("잘못된 파일 경로입니다.");
        }
        Path src = Paths.get(uploadDir, "tmp", "customFrames", filename);
        Path dstDir = Paths.get(uploadDir, "customFrames");
        Files.createDirectories(dstDir);
        Path dst = dstDir.resolve(filename);

        // move (같은 디스크면 빠름). 이미 있으면 덮어씀(정책 선택)
        Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING);

        return accessUrl + "/customFrames/" + filename;
    }
}
