package com.ldj.pojo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class Account {
    private Integer id;
    private Integer userId;
    private String name;
    private String type;
    private double balance;
    private LocalDateTime createdTime;
    private LocalDateTime updatedTime;
}
