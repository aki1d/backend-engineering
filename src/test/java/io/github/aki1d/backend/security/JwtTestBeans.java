package io.github.aki1d.backend.security;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

/** Lets slice tests in other packages use the production (package-private) JWT configuration. */
@TestConfiguration(proxyBeanMethods = false)
@Import(JwtConfig.class)
public class JwtTestBeans {}
