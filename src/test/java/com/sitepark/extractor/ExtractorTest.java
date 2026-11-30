package com.sitepark.extractor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sitepark.extractor.test.FileInfoTestParameter;
import com.sitepark.extractor.types.DocInfo;
import com.sitepark.extractor.types.ImageInfo;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.parser.Parser;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@SuppressWarnings({"PMD.UnitTestContainsTooManyAsserts", "PMD.UnitTestShouldIncludeAssert"})
class ExtractorTest {

  private static final System.Logger LOGGER = System.getLogger(ExtractorTest.class.getName());

  private final Extractor extractor = new Extractor();

  @AfterAll
  static void generateVibrantColorsReport() throws IOException {
    VibrantColorsReport.generate();
  }

  private static final String EXPECTION_FILE_SUFFIX = ".expected.json";

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("createDocsArguments")
  void testWithDocsArguments(Path path, DocInfo expected) throws ExtractionException {
    DocInfo docInfo = (DocInfo) this.extractor.extract(path);
    assertEquals(expected, docInfo, "unexpected docInfo");
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("createImagesArguments")
  void testWithImagesArguments(Path path, ImageInfo expected) throws ExtractionException {
    ImageInfo imageInfo = (ImageInfo) this.extractor.extract(path);
    assertThat(imageInfo)
        .as("unexpected imageInfo")
        .usingRecursiveComparison()
        .withEqualsForFieldsMatchingRegexes(
            ExtractorTest::isWithinColorTolerance, COLOR_CHANNEL_FIELDS)
        .isEqualTo(expected);
  }

  /**
   * The vibrant colors depend on the decoders of the platform (libjpeg, libvips): different versions
   * round a color channel differently.
   */
  private static final String COLOR_CHANNEL_FIELDS = "vibrantColors\\.\\w+\\.(red|green|blue)";

  private static final int COLOR_TOLERANCE = 2;

  private static boolean isWithinColorTolerance(Object actual, Object expected) {
    return actual instanceof Integer a
        && expected instanceof Integer e
        && Math.abs(a - e) <= COLOR_TOLERANCE;
  }

  @Test
  void testIfSupported() {
    assertTrue(this.extractor.isSupported("application/pdf"), "pdf should be supported");
  }

  @Test
  void testExtractionException() {
    Path path = Paths.get("src/test/resources/files/notfound");
    assertThrows(
        ExtractionException.class,
        () -> {
          this.extractor.extract(path);
        });
  }

  @Test
  void testWriteLimit() throws ExtractionException {
    Path path = Paths.get("src/test/resources/files/docs/Sample.pdf");
    Extractor extractor = new Extractor();
    extractor.setDefaultWriteLimit(10);
    DocInfo docInfo = (DocInfo) extractor.extract(path);

    assertEquals(
        10, docInfo.extractedContent().length(), "Content should be truncated after 10 characters");
  }

  @Test
  void testInvalidWriteLimit() throws ExtractionException {
    Extractor extractor = new Extractor();
    assertThrows(
        IllegalArgumentException.class,
        () -> {
          extractor.setDefaultWriteLimit(0);
        },
        "writeLimit must be greater then 0");
  }

  @Test
  void testWithBrokenPdf() throws ExtractionException {
    Path path = Paths.get("src/test/resources/files/docs/broken/pressemeldung.pdf");
    Extractor extractor = new Extractor();

    DocInfo docInfo = (DocInfo) extractor.extract(path);
    assertThat(docInfo.extractedContent())
        .withFailMessage("Unexpected content")
        .startsWith("Iseborjer Kinno Pressemitteilung Das");
  }

  @Test
  void testNoContentType() {
    Path path = Paths.get("src/test/resources/files/docs/Sample.pdf");
    Parser parser = mock();
    TikaInputStream inputstream = mock();
    Extractor extractor =
        new Extractor(parser, List.of()) {
          @Override
          protected TikaInputStream createInputStream(Path path, Metadata metadata) {
            return inputstream;
          }
        };
    ExtractionException e =
        assertThrows(
            ExtractionException.class,
            () -> {
              extractor.extract(path);
            });
    assertTrue(
        e.getMessage().contains("Content-Type"),
        "message should be contains 'Content-Type': " + e.getMessage());
  }

  @Test
  void testExtractWithNullPath() {
    assertThrows(
        NullPointerException.class,
        () -> this.extractor.extract((Path) null),
        "null path should throw NullPointerException");
  }

  @Test
  void testExtractWithWriteLimitAndNullPath() {
    assertThrows(
        NullPointerException.class,
        () -> this.extractor.extract(null, 100),
        "null path should throw NullPointerException");
  }

  @Test
  void testIsSupportedWithNullMediaType() {
    assertThrows(
        NullPointerException.class,
        () -> this.extractor.isSupported(null),
        "null mediaType should throw NullPointerException");
  }

  @Test
  void testUnsupported() {
    Path path = Paths.get("src/test/resources/files/unsupported/unsupported");
    assertThrows(
        UnsupportedMediaTypeException.class,
        () -> {
          this.extractor.extract(path);
        });
  }

  private static Stream<FileInfoTestParameter> createDocsArguments() throws IOException {
    return createArguments(Paths.get("src/test/resources/files/docs"), DocInfo.class);
  }

  private static Stream<FileInfoTestParameter> createImagesArguments() throws IOException {
    return createArguments(Paths.get("src/test/resources/files/images"), ImageInfo.class);
  }

  private static Stream<FileInfoTestParameter> createArguments(
      Path path, Class<? extends FileInfo> type) throws IOException {

    JsonMapper mapper = JsonMappers.builder().build();

    List<FileInfoTestParameter> arguments = new ArrayList<>();

    try (DirectoryStream<Path> dirStream = Files.newDirectoryStream(path)) {
      for (Path file : dirStream) {
        if (Files.isDirectory(file) || file.toString().endsWith(".expected.json")) {
          continue;
        }
        Path dir = file.getParent();
        if (dir == null) {
          continue;
        }
        Path json = dir.resolve(file.getFileName() + EXPECTION_FILE_SUFFIX);
        FileInfo fileInfo = mapper.readValue(json.toFile(), type);

        arguments.add(new FileInfoTestParameter(file, fileInfo));
      }
    }

    return arguments.stream();
  }

  @Test
  // Enable to create and update *.expected.json files
  @Disabled
  // ControlFlowInTest: a generator for the expected files, not a test with assertions
  @SuppressWarnings("PMD.ControlFlowInTest")
  void createNewExpectedJsonFiles() throws IOException, ExtractionException {
    JsonMapper mapper =
        JsonMappers.builder()
            .changeDefaultPropertyInclusion(
                inclusion -> inclusion.withValueInclusion(JsonInclude.Include.NON_NULL))
            .build();

    for (Path dir :
        List.of(
            Paths.get("src/test/resources/files/docs"),
            Paths.get("src/test/resources/files/images"))) {
      try (DirectoryStream<Path> dirStream = Files.newDirectoryStream(dir)) {
        for (Path file : dirStream) {
          if (Files.isDirectory(file) || file.toString().endsWith(".expected.json")) {
            continue;
          }
          try {
            FileInfo fileInfo = this.extractor.extract(file);
            Path json = dir.resolve(file.getFileName() + EXPECTION_FILE_SUFFIX);
            mapper.writeValue(json.toFile(), fileInfo);
          } catch (ExtractionException | JacksonException e) {
            LOGGER.log(
                System.Logger.Level.WARNING, "Unable to create expected file for " + file, e);
          }
        }
      }
    }
  }
}
