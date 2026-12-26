package com.aitravelplanner.integrations.media;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Kho ảnh Cloudinary qua REST (ADR-E11 mục 2, 3, 6, 8). Đọc tài nguyên bằng Admin API (Basic auth), xoá bằng
 * {@code destroy} có ký kèm {@code invalidate=true}. Log, lỗi không chứa khoá, chữ ký, URL ký.
 */
public class CloudinaryMediaStorage implements MediaStorage {

    static final String API_BASE = "https://api.cloudinary.com/v1_1/";
    static final String ALLOWED_FORMATS = "jpg,png,webp,heic,heif";
    static final String INCOMING_TRANSFORMATION = "c_limit,f_jpg,fl_force_strip,h_2048,w_2048";
    static final String THUMBNAIL = "c_fill,h_320,w_320";
    static final String MODERATION = "aws_rek";

    private final RestClient http;
    private final CloudinaryCredentials credentials;
    private final String apiBase;
    private final Clock clock;

    public CloudinaryMediaStorage(RestClient http, CloudinaryCredentials credentials, Clock clock) {
        this(http, credentials, API_BASE, clock);
    }

    CloudinaryMediaStorage(RestClient http, CloudinaryCredentials credentials, String apiBase, Clock clock) {
        this.http = http;
        this.credentials = credentials;
        this.apiBase = apiBase;
        this.clock = clock;
    }

    @Override
    public SignedUpload signUpload(String publicId, Instant timestamp, boolean moderate) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("allowed_formats", ALLOWED_FORMATS);
        if (moderate) {
            fields.put("moderation", MODERATION);
        }
        fields.put("overwrite", "false");
        fields.put("public_id", publicId);
        fields.put("timestamp", Long.toString(timestamp.getEpochSecond()));
        fields.put("transformation", INCOMING_TRANSFORMATION);
        fields.put("type", "authenticated");
        String signature = CloudinarySigning.signParams(fields, credentials.apiSecret());
        fields.put("api_key", credentials.apiKey());
        fields.put("signature", signature);
        return new SignedUpload(apiBase + credentials.cloudName() + "/image/upload", "POST", "file", Map.copyOf(fields));
    }

    @Override
    public StoredImage upload(String publicId, byte[] bytes) {
        SignedUpload signed = signUpload(publicId, clock.instant(), false);
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        signed.fields().forEach(form::add);
        form.add(signed.fileField(), new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return "photo";
            }
        });
        try {
            JsonNode body = http.post().uri(URI.create(signed.url())).contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(form).retrieve().body(JsonNode.class);
            if (body == null) {
                throw new MediaStoreUnavailableException("cloudinary upload returned no body");
            }
            return toStoredImage(body);
        } catch (RestClientResponseException e) {
            throw new MediaStoreUnavailableException("cloudinary upload failed status=" + e.getStatusCode().value());
        } catch (RestClientException e) {
            throw new MediaStoreUnavailableException("cloudinary upload failed: " + e.getClass().getSimpleName());
        }
    }

    @Override
    public Optional<StoredImage> find(String publicId) {
        JsonNode body;
        try {
            body = http.get()
                    .uri(URI.create(apiBase + credentials.cloudName() + "/resources/image/authenticated/" + publicId
                            + "?image_metadata=true"))
                    .headers(h -> h.setBasicAuth(credentials.apiKey(), credentials.apiSecret()))
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND)) {
                return Optional.empty();
            }
            throw new MediaStoreUnavailableException("cloudinary resource read failed status=" + e.getStatusCode().value());
        } catch (RestClientException e) {
            throw new MediaStoreUnavailableException("cloudinary resource read failed: " + e.getClass().getSimpleName());
        }
        if (body == null) {
            throw new MediaStoreUnavailableException("cloudinary resource read returned no body");
        }
        return Optional.of(toStoredImage(body));
    }

    static StoredImage toStoredImage(JsonNode body) {
        Integer width = positive(body.path("width"));
        Integer height = positive(body.path("height"));
        Instant createdAt;
        try {
            createdAt = Instant.parse(body.path("created_at").asText());
        } catch (DateTimeParseException e) {
            throw new MediaStoreUnavailableException("cloudinary resource has no created_at");
        }
        return new StoredImage(body.path("format").asText(""), body.path("bytes").asLong(0), width, height, createdAt,
                hasGps(body.path("image_metadata")), moderation(body.path("moderation")));
    }

    private static Integer positive(JsonNode n) {
        return n.isNumber() && n.asInt() > 0 ? n.asInt() : null;
    }

    /** Còn bất kỳ trường metadata nào tên bắt đầu bằng {@code GPS} (EXIF GPS IFD, XMP {@code exif:GPS…}). */
    static boolean hasGps(JsonNode metadata) {
        if (metadata == null || !metadata.isObject()) {
            return false;
        }
        Iterator<String> names = metadata.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            int colon = name.indexOf(':');
            String local = colon >= 0 ? name.substring(colon + 1) : name;
            if (local.regionMatches(true, 0, "GPS", 0, 3)) {
                return true;
            }
        }
        return false;
    }

    private static StoredImage.Moderation moderation(JsonNode moderation) {
        if (moderation == null || !moderation.isArray() || moderation.isEmpty()) {
            return StoredImage.Moderation.NONE;
        }
        StoredImage.Moderation result = StoredImage.Moderation.APPROVED;
        for (JsonNode m : moderation) {
            String status = m.path("status").asText("");
            switch (status) {
                case "rejected" -> {
                    return StoredImage.Moderation.REJECTED;
                }
                case "approved" -> {
                    // giữ
                }
                default -> result = StoredImage.Moderation.PENDING;
            }
        }
        return result;
    }

    @Override
    public String resign(Map<String, String> fields) {
        return CloudinarySigning.signParams(fields, credentials.apiSecret());
    }

    @Override
    public void delete(String publicId) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("invalidate", "true");
        params.put("public_id", publicId);
        params.put("timestamp", Long.toString(clock.instant().getEpochSecond()));
        params.put("type", "authenticated");
        String signature = CloudinarySigning.signParams(params, credentials.apiSecret());
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        params.forEach(form::add);
        form.add("api_key", credentials.apiKey());
        form.add("signature", signature);
        try {
            JsonNode body = http.post()
                    .uri(URI.create(apiBase + credentials.cloudName() + "/image/destroy"))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(JsonNode.class);
            String result = body == null ? "" : body.path("result").asText("");
            if (!"ok".equals(result) && !"not found".equals(result)) {
                throw new MediaStoreUnavailableException("cloudinary destroy result=" + result);
            }
        } catch (RestClientResponseException e) {
            HttpStatusCode code = e.getStatusCode();
            if (code.isSameCodeAs(HttpStatus.NOT_FOUND)) {
                return;
            }
            throw new MediaStoreUnavailableException("cloudinary destroy failed status=" + code.value());
        } catch (RestClientException e) {
            throw new MediaStoreUnavailableException("cloudinary destroy failed: " + e.getClass().getSimpleName());
        }
    }

    @Override
    public String deliveryUrl(String publicId, boolean thumbnail) {
        return CloudinarySigning.deliveryUrl(credentials.cloudName(), credentials.apiSecret(),
                thumbnail ? THUMBNAIL : null, publicId);
    }
}
