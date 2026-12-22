package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@link UploadedFile}: a stream-based contract with no concrete
 * implementation in this module (the runtime, {@code kekrop-web-core}, provides one) — exercised here
 * through a minimal fake, proving the contract itself is usable and stream-based rather than
 * {@code byte[]}-based.
 *
 * <p>Pins {@code WEB-BODY-4}.
 */
@DisplayName("UploadedFile contract")
class UploadedFileContractTest {

    @Test
    @DisplayName("content() returns an InputStream, never byte[]")
    void contentIsStreamBased() throws NoSuchMethodException {
        Method content = UploadedFile.class.getDeclaredMethod("content");

        assertThat(content.getReturnType()).isEqualTo(InputStream.class);
    }

    @Test
    @DisplayName("a minimal implementation round-trips fileName/contentType/size/content")
    void minimalImplementationRoundTrips() throws Exception {
        byte[] bytes = "hello".getBytes();
        UploadedFile file =
                new UploadedFile() {
                    @Override
                    public @NotNull String fileName() {
                        return "report.pdf";
                    }

                    @Override
                    public @NotNull String contentType() {
                        return "application/pdf";
                    }

                    @Override
                    public long size() {
                        return bytes.length;
                    }

                    @Override
                    public @NotNull InputStream content() {
                        return new ByteArrayInputStream(bytes);
                    }
                };

        assertThat(file.fileName()).isEqualTo("report.pdf");
        assertThat(file.contentType()).isEqualTo("application/pdf");
        assertThat(file.size()).isEqualTo(5L);
        try (InputStream content = file.content()) {
            assertThat(content.readAllBytes()).isEqualTo(bytes);
        }
    }

    @Test
    @DisplayName(
            "is a public interface declaring exactly fileName, contentType, size and content, and no byte[] accessor")
    void declaresExactlyTheFourStreamBasedAccessors() throws NoSuchMethodException {
        assertThat(UploadedFile.class.isInterface()).isTrue();
        assertThat(Modifier.isPublic(UploadedFile.class.getModifiers())).isTrue();
        assertThat(UploadedFile.class.getDeclaredMethods())
                .extracting(Method::getName)
                .containsExactlyInAnyOrder("fileName", "contentType", "size", "content");
        assertThat(UploadedFile.class.getDeclaredMethod("fileName").getReturnType())
                .isEqualTo(String.class);
        assertThat(UploadedFile.class.getDeclaredMethod("contentType").getReturnType())
                .isEqualTo(String.class);
        assertThat(UploadedFile.class.getDeclaredMethod("size").getReturnType())
                .isEqualTo(long.class);
        assertThat(UploadedFile.class.getDeclaredMethod("content").getExceptionTypes())
                .containsExactly(IOException.class);
        for (Method method : UploadedFile.class.getDeclaredMethods()) {
            assertThat(method.getReturnType())
                    .as("return type of %s", method.getName())
                    .isNotEqualTo(byte[].class);
            assertThat(method.getParameterCount())
                    .as("parameters of %s", method.getName())
                    .isZero();
        }
    }
}
