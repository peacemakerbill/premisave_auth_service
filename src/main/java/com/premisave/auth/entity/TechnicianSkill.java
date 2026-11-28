package com.premisave.auth.entity;

import com.premisave.auth.enums.SkillLevel;
import lombok.Data;

/** One skill with how good the technician says they are at it, for example "Pipe fitting, expert". */
@Data
public class TechnicianSkill {

    private String name;
    private SkillLevel level = SkillLevel.INTERMEDIATE;
    private Integer years;

    public TechnicianSkill() {
    }

    public TechnicianSkill(String name, SkillLevel level, Integer years) {
        this.name = name;
        this.level = level;
        this.years = years;
    }
}
