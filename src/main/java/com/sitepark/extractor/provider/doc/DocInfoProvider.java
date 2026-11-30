package com.sitepark.extractor.provider.doc;

import com.sitepark.extractor.ExtractionException;
import com.sitepark.extractor.FileInfoProvider;
import com.sitepark.extractor.MediaType;
import com.sitepark.extractor.types.DocInfo;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.Property;
import org.apache.tika.metadata.TikaCoreProperties;
import org.apache.tika.utils.TikaDates;
import org.jspecify.annotations.Nullable;

/**
 * {@link FileInfoProvider} implementation that creates {@link DocInfo} objects for document
 * formats: PDF, RTF, OpenDocument and Microsoft Office (legacy and Open XML).
 */
public class DocInfoProvider implements FileInfoProvider<DocInfo> {

  private static final Set<MediaType> SUPPORTED_TYPES =
      Collections.unmodifiableSet(
          new HashSet<>(
              Arrays.asList(
                  MediaType.application("rtf"),
                  MediaType.application("pdf"),

                  // OpenOffice
                  MediaType.application("vnd.oasis.opendocument.text"),
                  MediaType.application("vnd.oasis.opendocument.presentation"),
                  MediaType.application("vnd.oasis.opendocument.spreadsheet"),

                  // Microsoft
                  MediaType.application("msword"),
                  MediaType.application("vnd.ms-powerpoint"),
                  MediaType.application("vnd.ms-excel"),
                  MediaType.application(
                      "vnd.openxmlformats-officedocument.wordprocessingml.document"),
                  MediaType.application("vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
                  MediaType.application(
                      "vnd.openxmlformats-officedocument.presentationml.presentation"),
                  // Compatibility
                  MediaType.application("vnd.openxmlformats-officedocument.wordprocessingml"),
                  MediaType.application("vnd.openxmlformats-officedocument.spreadsheetml"),
                  MediaType.application("vnd.openxmlformats-officedocument.presentationml"))));

  /**
   * Returns {@code true} if the given MIME type string is among the supported document types.
   *
   * @param mediaType the MIME type string to check
   * @return {@code true} if supported, {@code false} otherwise
   * @throws NullPointerException if {@code type} is {@code null}
   */
  public static boolean isSupported(MediaType mediaType) {
    Objects.requireNonNull(mediaType, "type must not be null");
    return SUPPORTED_TYPES.contains(mediaType);
  }

  /** {@inheritDoc} */
  @Override
  public Set<MediaType> getSupportedTypes() {
    return SUPPORTED_TYPES;
  }

  /**
   * Creates a {@link DocInfo} by extracting title, description, creation date, last-modification
   * date and text content from the given Tika {@link Metadata}.
   *
   * @param metadata the Tika metadata produced during parsing
   * @param extractedContent the plain-text content extracted from the document, may be {@code null}
   * @return a new {@link DocInfo} instance; never {@code null}
   * @throws NullPointerException if {@code metadata} is {@code null}
   */
  @Override
  public DocInfo create(Path path, MediaType mediaType, Metadata metadata, String extractedContent)
      throws ExtractionException {
    Objects.requireNonNull(metadata, "metadata must not be null");
    return DocInfo.builder()
        .mediaType(mediaType)
        .title(this.getTitle(metadata))
        .description(this.getDescription(metadata))
        .creationDate(this.getCreationDate(metadata))
        .lastModificationDate(this.getLastModifiedDate(metadata))
        .extractedContent(extractedContent)
        .build();
  }

  private @Nullable String getTitle(Metadata metadata) {
    return this.getFirstString(metadata, TikaCoreProperties.TITLE);
  }

  private @Nullable String getDescription(Metadata metadata) {
    return this.getFirstString(metadata, TikaCoreProperties.DESCRIPTION);
  }

  private @Nullable Long getCreationDate(Metadata metadata) {
    return this.getDate(metadata, TikaCoreProperties.CREATED);
  }

  private @Nullable Long getLastModifiedDate(Metadata metadata) {
    return this.getDate(metadata, TikaCoreProperties.MODIFIED);
  }

  /**
   * Reads a date property. Unlike {@link Metadata#getDate(Property)}, which reads a value without a
   * time zone as UTC since Tika 4, such a value is read in the system default time zone: documents
   * like ODF or RTF store the local time of the author without a zone.
   */
  private @Nullable Long getDate(Metadata metadata, Property name) {
    String value = metadata.get(name);
    if (value == null) {
      return null;
    }
    return TikaDates.parse(value)
        .filter(TikaDates.ParsedDate::isFullPrecision)
        .map(DocInfoProvider::toInstant)
        .map(Instant::toEpochMilli)
        .orElse(null);
  }

  // LawOfDemeter: reading the parsed date value object is the purpose of this method
  @SuppressWarnings("PMD.LawOfDemeter")
  private static Instant toInstant(TikaDates.ParsedDate date) {
    if (date.hasZone() || date.getPrecision() == TikaDates.Precision.DAY) {
      return date.toInstant();
    }
    return date.getLocalDateTime().atZone(ZoneId.systemDefault()).toInstant();
  }

  private @Nullable String getFirstString(Metadata metadata, Property name) {

    String[] value = metadata.getValues(name);
    if (value.length == 0) {
      return null;
    }

    return value[0];
  }
}
