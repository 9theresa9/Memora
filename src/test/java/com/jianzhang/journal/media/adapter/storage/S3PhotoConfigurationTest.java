package com.jianzhang.journal.media.adapter.storage;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class S3PhotoConfigurationTest {
    @Test void s3ConfigurationRejectsCleartextPublicEndpointAndMissingCredentials(){
        var config=new S3PhotoConfiguration();
        assertThatThrownBy(()->config.photoS3Client("http://example.com","us-east-1","test","test")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("HTTPS");
        assertThatThrownBy(()->config.photoS3Client("https://example.com","us-east-1","","")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("credentials");
    }
}
