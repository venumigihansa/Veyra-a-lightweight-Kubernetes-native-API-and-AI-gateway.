package com.gihansa.gateway.kubernetes;

import com.gihansa.gateway.config.ConfigurationSnapshotStore;
import com.gihansa.gateway.proxy.UpstreamClientRegistry;
import io.netty.handler.ssl.util.SelfSignedCertificate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.server.reactive.HttpHandler;
import java.nio.file.*;
import java.time.Instant;
import java.util.List;
import javax.net.ssl.*;
import java.security.cert.X509Certificate;
import static org.assertj.core.api.Assertions.*;

class KubernetesListenerManagerTest {
    @TempDir Path directory;
    private int freePort() throws Exception { try(var socket=new java.net.ServerSocket(0)){return socket.getLocalPort();} }
    private SnapshotEnvelope envelope(long version,int port) {
        var config=new GatewayApiConfiguration("gateway",List.of(new GatewayApiConfiguration.Listener("https",port,port,"example.org","HTTPS",directory.resolve("https").toString())),List.of());
        return new SnapshotEnvelope(1,"gateway",version,"test",Instant.now(),config);
    }
    private void mount(SelfSignedCertificate certificate) throws Exception {
        Files.copy(certificate.certificate().toPath(),directory.resolve("https.crt"),StandardCopyOption.REPLACE_EXISTING);
        Files.copy(certificate.privateKey().toPath(),directory.resolve("https.key"),StandardCopyOption.REPLACE_EXISTING);
    }
    private X509Certificate peer(int port) throws Exception {
        var tls=SSLContext.getInstance("TLS");
        // Test-only trust manager: we assert the exact peer certificate below, not a public trust chain.
        tls.init(null,new TrustManager[]{new X509TrustManager(){public void checkClientTrusted(X509Certificate[] c,String a){}public void checkServerTrusted(X509Certificate[] c,String a){}public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}}},null);
        try(var socket=(SSLSocket)tls.getSocketFactory().createSocket("127.0.0.1",port)) {
            socket.setSoTimeout(5000);var parameters=socket.getSSLParameters();parameters.setServerNames(List.of(new SNIHostName("example.org")));socket.setSSLParameters(parameters);
            socket.startHandshake();return (X509Certificate)socket.getSession().getPeerCertificates()[0];
        }
    }
    @Test void rotatesCertificateWithoutChangingSnapshotAndClosesRemovedListener() throws Exception {
        var first=new SelfSignedCertificate("example.org");
        var second=new SelfSignedCertificate("example.org");
        var clients=new UpstreamClientRegistry();
        var store=new ConfigurationSnapshotStore(new GatewayApiCompiler().compile(new GatewayApiConfiguration("gateway",List.of(),List.of())),clients);
        var beans=new StaticListableBeanFactory();beans.addBean("http",(HttpHandler)(request,response)->response.setComplete());
        var manager=new KubernetesListenerManager(store,beans.getBeanProvider(HttpHandler.class),directory.toString(),new com.gihansa.gateway.reliability.GatewayDrainManager());
        int port=freePort();
        try {
            mount(first);manager.install(envelope(1,port));
            assertThat(peer(port).getSerialNumber()).isEqualTo(first.cert().getSerialNumber());
            mount(second);manager.rotateCertificates();
            assertThat(peer(port).getSerialNumber()).isEqualTo(second.cert().getSerialNumber());
            assertThat(store.version()).isEqualTo(1);
            var empty=new GatewayApiConfiguration("gateway",List.of(),List.of());
            manager.install(new SnapshotEnvelope(1,"gateway",2,"test",Instant.now(),empty));
            assertThat(store.state().listeners().listeners()).isEmpty();
        } finally {manager.stop();clients.close();first.delete();second.delete();}
    }
}
