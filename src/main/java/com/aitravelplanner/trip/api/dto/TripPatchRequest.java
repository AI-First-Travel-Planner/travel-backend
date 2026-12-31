package com.aitravelplanner.trip.api.dto;

import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.trip.application.TripPatch;
import com.aitravelplanner.trip.application.TripPatch.Field;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Đọc body {@code PATCH /trip/trips/{tripId}} ({@code application/merge-patch+json}, {@code trip-api.md} §2.5) từ cây
 * JSON để phân biệt field vắng với field {@code null}. Kiểu JSON kiểm chặt như {@code POST} (TASK-005 §6): sai kiểu,
 * body không phải đối tượng ⇒ {@code 400 COMMON_BAD_REQUEST}. Thiếu {@code version} ⇒
 * {@code 422 COMMON_VALIDATION_FAILED}. Field lạ bị bỏ qua.
 */
public final class TripPatchRequest {

    private TripPatchRequest() {
    }

    public static TripPatch parse(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw badRequest();
        }
        JsonNode version = body.get("version");
        if (version == null || version.isNull()) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS,
                    List.of(new FieldErrorItem("version", ErrorCode.COMMON_VALIDATION_FAILED.name(),
                            ErrorCode.COMMON_VALIDATION_FAILED.messageVi()))));
        }
        if (!version.isIntegralNumber() || !version.canConvertToInt()) {
            throw badRequest();
        }
        return new TripPatch(version.intValue(),
                field(body, "destinationIds", TripPatchRequest::strings),
                field(body, "startDate", TripPatchRequest::string),
                field(body, "endDate", TripPatchRequest::string),
                field(body, "budgetVnd", TripPatchRequest::longValue),
                field(body, "departureTime", TripPatchRequest::string),
                field(body, "returnTime", TripPatchRequest::string),
                field(body, "travelerCount", TripPatchRequest::intValue),
                field(body, "interests", TripPatchRequest::strings),
                field(body, "preferredTransport", TripPatchRequest::string),
                field(body, "intercityTransport", TripPatchRequest::string),
                field(body, "spendingBudgetVnd", TripPatchRequest::longValue));
    }

    private static <T> Field<T> field(JsonNode body, String name, Function<JsonNode, T> read) {
        if (!body.has(name)) {
            return Field.absent();
        }
        JsonNode node = body.get(name);
        return Field.of(node.isNull() ? null : read.apply(node));
    }

    private static String string(JsonNode node) {
        if (!node.isTextual()) {
            throw badRequest();
        }
        return node.textValue();
    }

    private static Long longValue(JsonNode node) {
        if (!node.isIntegralNumber() || !node.canConvertToLong()) {
            throw badRequest();
        }
        return node.longValue();
    }

    private static Integer intValue(JsonNode node) {
        if (!node.isIntegralNumber() || !node.canConvertToInt()) {
            throw badRequest();
        }
        return node.intValue();
    }

    /** Mảng chuỗi; phần tử {@code null} giữ nguyên để bộ kiểm báo lỗi tại {@code field[i]} như {@code POST}. */
    private static List<String> strings(JsonNode node) {
        if (!node.isArray()) {
            throw badRequest();
        }
        List<String> out = new ArrayList<>(node.size());
        for (JsonNode item : node) {
            out.add(item.isNull() ? null : string(item));
        }
        return out;
    }

    private static ApiException badRequest() {
        return new ApiException(ErrorCode.COMMON_BAD_REQUEST);
    }
}
