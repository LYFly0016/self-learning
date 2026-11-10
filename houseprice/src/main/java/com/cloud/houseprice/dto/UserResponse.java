package com.cloud.houseprice.dto;

import com.cloud.houseprice.entity.User;
import lombok.Data;

@Data
public class UserResponse {

    private Long id;
    private String username;
    private String nickname;

    public static UserResponse from(User user) {
        UserResponse response = new UserResponse();

        response.setId(user.getId());
        response.setUsername(user.getUsername());
        response.setNickname(user.getNickname());

        return response;
    }
}