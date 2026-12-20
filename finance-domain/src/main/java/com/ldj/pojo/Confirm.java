package com.ldj.pojo;

import lombok.Data;

import java.util.List;

@Data
public class Confirm {
    private boolean confirmAll;
    private List<Txn> corrections;
    private Integer confirmed;
    private Integer corrected;
    private Integer rulesUpdated;
    private Integer duplicateCount;

}
