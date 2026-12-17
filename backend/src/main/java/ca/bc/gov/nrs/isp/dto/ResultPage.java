package ca.bc.gov.nrs.isp.dto;

import java.util.List;

/**
 * One page of a list.
 *
 * @param page zero-based index of this page
 * @param size the page size applied
 * @param totalElements rows matching the filters across every page
 */
public record ResultPage<T>(
    List<T> content, int page, int size, long totalElements, int totalPages) {

  public static <T> ResultPage<T> of(List<T> content, int page, int size, long totalElements) {
    int totalPages = (int) ((totalElements + size - 1) / size);
    return new ResultPage<>(content, page, size, totalElements, totalPages);
  }
}
