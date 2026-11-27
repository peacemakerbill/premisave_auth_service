package com.premisave.auth.settings;

import org.springframework.data.mongodb.repository.MongoRepository;

public interface RuntimeSettingRepository extends MongoRepository<RuntimeSetting, String> {
}
