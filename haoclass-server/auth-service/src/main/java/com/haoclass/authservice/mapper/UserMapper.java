package com.haoclass.authservice.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.haoclass.authservice.entity.User;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户 Mapper
 */
@Mapper
public interface UserMapper extends BaseMapper<User> {
}
