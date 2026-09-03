package com.gihansa.controlplane;

import com.gihansa.controlplane.config.ControlPlaneSecurityProperties;
import com.gihansa.controlplane.config.ConfigurationDistributionProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties({ControlPlaneSecurityProperties.class, ConfigurationDistributionProperties.class})
public class ControlPlaneApplication {

	public static void main(String[] args) {
		SpringApplication.run(ControlPlaneApplication.class, args);
	}

}
