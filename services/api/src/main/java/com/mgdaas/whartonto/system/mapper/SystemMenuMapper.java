package com.mgdaas.whartonto.system.mapper;

import com.mgdaas.whartonto.system.model.MenuItem;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface SystemMenuMapper {
    List<MenuItem> findMenuItems();

    void deleteMenuItems();

    void insertMenuItem(MenuItem menuItem);
}
