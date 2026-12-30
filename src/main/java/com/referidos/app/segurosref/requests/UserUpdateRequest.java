package com.referidos.app.segurosref.requests;

import org.springframework.web.multipart.MultipartFile;

public record UserUpdateRequest(
    String name,
    String surname,
    String phone,
    String address,
    String dateOfBirth,
    MultipartFile profilePicture,
    String streetName,
    Integer building,
    String regionCode,
    String city,
    String communeCode
) {
    public UserUpdateRequest(String name,String surname,String phone,String address,String dateOfBirth,MultipartFile profilePicture) {
        this(name,surname,phone,address,dateOfBirth,profilePicture,null,null,null,null,null);
    }

}
