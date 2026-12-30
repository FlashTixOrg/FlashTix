package ma.flashtix.waitingroom.config;

import java.time.Duration;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Appels vers Catalog : adresse trouvée par Eureka, sans jeton car la lecture d'un événement est publique. */
@Configuration
public class CatalogClientConfig {

    @Bean
    @LoadBalanced
    public RestClient.Builder catalogRestClientBuilder() {
        SimpleClientHttpRequestFactory http = new SimpleClientHttpRequestFactory();
        http.setConnectTimeout(Duration.ofSeconds(2));
        http.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder().requestFactory(http);
    }
}
