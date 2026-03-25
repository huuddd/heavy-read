package com.example.platform.common;

/**
 * ResourceNotFoundException — Exception khi resource không tìm thấy (HTTP 404).
 *
 * <p>Dùng thay vì trả Optional.empty() từ controller — Clean Code principle:
 * exception cho exceptional case, không dùng null để signal "not found".
 *
 * <p>GlobalExceptionHandler sẽ catch exception này và trả HTTP 404.
 */
public class ResourceNotFoundException extends RuntimeException {

    private final String resourceType;
    private final Object resourceId;

    public ResourceNotFoundException(String resourceType, Object resourceId) {
        super(String.format("%s not found with id: %s", resourceType, resourceId));
        this.resourceType = resourceType;
        this.resourceId = resourceId;
    }

    public String getResourceType() {
        return resourceType;
    }

    public Object getResourceId() {
        return resourceId;
    }
}
