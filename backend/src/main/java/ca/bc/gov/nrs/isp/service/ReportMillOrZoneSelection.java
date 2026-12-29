package ca.bc.gov.nrs.isp.service;

import ca.bc.gov.nrs.isp.dto.Mill;
import ca.bc.gov.nrs.isp.exception.ValidationConstraintViolationException;
import ca.bc.gov.nrs.isp.repository.MillRepository;
import ca.bc.gov.nrs.isp.repository.SellPriceZoneCodeRepository;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

/**
 * The mills or zones a report covers, checked and written the way the report procedures and the
 * report heading need them.
 */
@Component
@Profile("oracle")
public class ReportMillOrZoneSelection {

  /** The report procedures copy the list into a variable this long and fail on a longer list. */
  static final int MAX_PROCEDURE_LIST_LENGTH = 1500;

  /** The heading has room for this many names. */
  static final int MAX_NAMES_IN_HEADING = 5;

  private final MillRepository millRepository;
  private final SellPriceZoneCodeRepository sellPriceZoneCodeRepository;

  public ReportMillOrZoneSelection(
      MillRepository millRepository, SellPriceZoneCodeRepository sellPriceZoneCodeRepository) {
    this.millRepository = millRepository;
    this.sellPriceZoneCodeRepository = sellPriceZoneCodeRepository;
  }

  /**
   * One of {@code millIds} and {@code sellPriceZoneCodes} is null, which a report procedure reads
   * as no restriction.
   *
   * @param millIds comma-separated {@code MILL_ID}s
   * @param sellPriceZoneCodes comma-separated zone codes
   * @param names the mills or zones for the report heading, one a line
   */
  public record MillsOrZones(String millIds, String sellPriceZoneCodes, String names) {}

  public MillsOrZones of(List<Long> millIds, List<String> sellPriceZoneCodes) {
    if (CollectionUtils.isEmpty(millIds) == CollectionUtils.isEmpty(sellPriceZoneCodes)) {
      throw new ValidationConstraintViolationException("Choose mills or zones, but not both.");
    }
    if (CollectionUtils.isEmpty(millIds)) {
      return new MillsOrZones(
          null, procedureList(sellPriceZoneCodes), headingNames(zoneNames(sellPriceZoneCodes)));
    }
    return new MillsOrZones(procedureList(millIds), null, headingNames(millNames(millIds)));
  }

  private static String procedureList(Collection<?> values) {
    String list = values.stream().map(String::valueOf).collect(Collectors.joining(","));
    if (list.length() > MAX_PROCEDURE_LIST_LENGTH) {
      throw new ValidationConstraintViolationException(
          "Too many mills for one report. Choose fewer mills, or choose zones instead.");
    }
    return list;
  }

  private List<String> millNames(List<Long> millIds) {
    return millRepository.findAll().stream()
        .filter(mill -> millIds.contains(mill.millId()))
        .sorted(Comparator.comparing(Mill::millNumber))
        .map(mill -> mill.millNumber() + " - " + mill.millName())
        .toList();
  }

  private List<String> zoneNames(List<String> sellPriceZoneCodes) {
    return sellPriceZoneCodeRepository.findAll().stream()
        .filter(zone -> sellPriceZoneCodes.contains(zone.ispSellPriceZoneCode()))
        .map(zone -> zone.ispSellPriceZoneCode() + " - " + zone.description())
        .toList();
  }

  private static String headingNames(List<String> names) {
    int namesLeftOut = names.size() - MAX_NAMES_IN_HEADING;
    return Stream.concat(
            names.stream().limit(MAX_NAMES_IN_HEADING),
            namesLeftOut > 0 ? Stream.of("and " + namesLeftOut + " more") : Stream.empty())
        .collect(Collectors.joining("\n"));
  }
}
