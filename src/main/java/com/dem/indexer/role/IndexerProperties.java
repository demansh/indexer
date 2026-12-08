package com.dem.indexer.role;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("indexer")
public record IndexerProperties(@DefaultValue("api") IndexerRole role) {}
