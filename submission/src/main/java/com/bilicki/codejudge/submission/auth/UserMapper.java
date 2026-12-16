package com.bilicki.codejudge.submission.auth;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface UserMapper {
    @Mapping(target = "userId", source = "id")
    RegisterResponse toRegisterResponse(User user);
}
